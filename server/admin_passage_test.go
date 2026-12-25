package main

import (
	"bytes"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"testing"
)

func TestAdminTelemetryAndVIPPassages(t *testing.T) {
	db, err := openDB(":memory:")
	if err != nil {
		t.Fatalf("openDB: %v", err)
	}
	defer db.Close()

	auth, err := newAuthManager("test-secret-key-at-least-32-chars-long!!", ":memory:")
	if err != nil {
		t.Fatalf("newAuthManager: %v", err)
	}

	srv := &Server{
		db:          db,
		auth:        auth,
		aiModel:     "test-model",
		adminEmails: parseAdminEmails(""),
	}
	ts := httptest.NewServer(srv.routes())
	defer ts.Close()

	doJSON := func(method, path, token string, payload any) (*http.Response, map[string]any) {
		t.Helper()
		var body *bytes.Reader
		if payload != nil {
			raw, _ := json.Marshal(payload)
			body = bytes.NewReader(raw)
		} else {
			body = bytes.NewReader(nil)
		}
		req, err := http.NewRequest(method, ts.URL+path, body)
		if err != nil {
			t.Fatalf("new request: %v", err)
		}
		if payload != nil {
			req.Header.Set("Content-Type", "application/json")
		}
		if token != "" {
			req.Header.Set("Authorization", "Bearer "+token)
		}
		resp, err := http.DefaultClient.Do(req)
		if err != nil {
			t.Fatalf("do request: %v", err)
		}
		defer resp.Body.Close()
		var out map[string]any
		_ = json.NewDecoder(resp.Body).Decode(&out)
		return resp, out
	}

	// 1. First registered user becomes owner (admin + automatic VIP)
	resp, adminReg := doJSON("POST", "/api/auth/register", "", map[string]string{
		"email":    "owner@example.com",
		"password": "StrongPassword123",
	})
	if resp.StatusCode != http.StatusCreated {
		t.Fatalf("owner register status=%d body=%v", resp.StatusCode, adminReg)
	}
	adminToken := adminReg["token"].(string)
	adminUser := adminReg["user"].(map[string]any)
	if adminUser["isAdmin"] != true || adminUser["isVip"] != true {
		t.Fatalf("expected owner to be admin & vip, got %v", adminUser)
	}

	// 2. Second user is normal non-VIP user
	resp, userReg := doJSON("POST", "/api/auth/register", "", map[string]string{
		"email":    "reader@example.com",
		"password": "StrongPassword123",
	})
	if resp.StatusCode != http.StatusCreated {
		t.Fatalf("reader register status=%d", resp.StatusCode)
	}
	readerToken := userReg["token"].(string)
	readerUser := userReg["user"].(map[string]any)
	if readerUser["isAdmin"] != false || readerUser["isVip"] != false {
		t.Fatalf("expected reader to be non-admin & non-vip, got %v", readerUser)
	}

	// 3. Non-VIP cannot access admin dashboard or save VIP passages
	resp, _ = doJSON("GET", "/api/admin/dashboard", readerToken, nil)
	if resp.StatusCode != http.StatusForbidden {
		t.Fatalf("expected 403 on admin dashboard for normal user, got %d", resp.StatusCode)
	}
	resp, errBody := doJSON("POST", "/api/passages", readerToken, map[string]string{
		"content": "Learning a language is a marathon, not a sprint. Consistency beats intensity every single time.",
	})
	if resp.StatusCode != http.StatusForbidden || errBody["code"] != "VIP_REQUIRED" {
		t.Fatalf("expected 403 VIP_REQUIRED on passage save, got %d %v", resp.StatusCode, errBody)
	}

	// 4. Admin generates a VIP code, reader redeems it and saves + edits an article
	resp, codeRes := doJSON("POST", "/api/admin/vip-codes", adminToken, map[string]any{
		"days":  30,
		"count": 1,
	})
	if resp.StatusCode != http.StatusCreated {
		t.Fatalf("create vip code status=%d body=%v", resp.StatusCode, codeRes)
	}
	codes := codeRes["codes"].([]any)
	vipCode := codes[0].(map[string]any)["code"].(string)

	resp, redeemRes := doJSON("POST", "/api/vip/redeem", readerToken, map[string]string{"code": vipCode})
	if resp.StatusCode != http.StatusOK {
		t.Fatalf("redeem status=%d body=%v", resp.StatusCode, redeemRes)
	}

	resp, addPassageRes := doJSON("POST", "/api/passages", readerToken, map[string]string{
		"title":   "Language Marathon",
		"content": "Learning a language is a marathon, not a sprint. Consistency beats intensity every single time.",
	})
	if resp.StatusCode != http.StatusCreated {
		t.Fatalf("vip passage save failed: status=%d body=%v", resp.StatusCode, addPassageRes)
	}
	passageObj := addPassageRes["passage"].(map[string]any)
	passageID := passageObj["id"].(string)

	resp, updatedPassage := doJSON("PATCH", "/api/passages/"+passageID, readerToken, map[string]any{
		"note": "Key takeaway: daily consistency.",
		"analysis": map[string]any{
			"summary":     "语言学习重在坚持",
			"translation": "学习一门语言是一场马拉松，而不是短跑。坚持永远胜过一时的猛冲。",
			"keyPhrases": []map[string]string{
				{"phrase": "a marathon, not a sprint", "meaning": "持久战而非短跑", "note": "常见比喻"},
			},
		},
	})
	if resp.StatusCode != http.StatusOK || updatedPassage["note"] != "Key takeaway: daily consistency." {
		t.Fatalf("update passage failed: status=%d body=%v", resp.StatusCode, updatedPassage)
	}

	// 5. Verify admin dashboard metrics & /admin HTML
	resp, dash := doJSON("GET", "/api/admin/dashboard", adminToken, nil)
	if resp.StatusCode != http.StatusOK {
		t.Fatalf("admin dashboard status=%d body=%v", resp.StatusCode, dash)
	}
	ov := dash["overview"].(map[string]any)
	if int(ov["totalUsers"].(float64)) != 2 || int(ov["totalPassages"].(float64)) != 1 {
		t.Fatalf("unexpected overview metrics: %v", ov)
	}
	if int(ov["totalVisits"].(float64)) < 3 {
		t.Fatalf("expected telemetry visits >= 3, got %v", ov["totalVisits"])
	}

	adminPageResp, err := http.Get(ts.URL + "/admin")
	if err != nil || adminPageResp.StatusCode != http.StatusOK {
		t.Fatalf("GET /admin failed: %v", err)
	}
	_ = adminPageResp.Body.Close()
}
