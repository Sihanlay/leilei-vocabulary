package main

import (
	"bytes"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"testing"
)

func newTestServer(t *testing.T) http.Handler {
	t.Helper()
	db, err := openDB(":memory:")
	if err != nil {
		t.Fatalf("openDB: %v", err)
	}
	t.Cleanup(func() { _ = db.Close() })
	auth, err := newAuthManager("test-secret-key-at-least-32-chars!!", ":memory:")
	if err != nil {
		t.Fatalf("newAuthManager: %v", err)
	}
	return (&Server{db: db, auth: auth}).routes()
}

func doReq(t *testing.T, h http.Handler, method, path, token string, body any) *httptest.ResponseRecorder {
	t.Helper()
	var buf bytes.Buffer
	if body != nil {
		if err := json.NewEncoder(&buf).Encode(body); err != nil {
			t.Fatal(err)
		}
	}
	req := httptest.NewRequest(method, path, &buf)
	req.Header.Set("Content-Type", "application/json")
	if token != "" {
		req.Header.Set("Authorization", "Bearer "+token)
	}
	rec := httptest.NewRecorder()
	h.ServeHTTP(rec, req)
	return rec
}

func TestAuthWordsAndCategoriesFlow(t *testing.T) {
	h := newTestServer(t)

	// Health check (/health and /healthz)
	for _, path := range []string{"/health", "/healthz"} {
		rec := doReq(t, h, http.MethodGet, path, "", nil)
		if rec.Code != http.StatusOK {
			t.Fatalf("expected 200 on %s, got %d", path, rec.Code)
		}
	}

	// 1. Register with email
	rec := doReq(t, h, http.MethodPost, "/api/auth/register", "", map[string]string{
		"email":    "Learner@Example.com",
		"password": "password123",
	})
	if rec.Code != http.StatusCreated {
		t.Fatalf("expected 201, got %d: %s", rec.Code, rec.Body.String())
	}
	var authResp struct {
		Token string   `json:"token"`
		User  AuthUser `json:"user"`
	}
	if err := json.Unmarshal(rec.Body.Bytes(), &authResp); err != nil {
		t.Fatal(err)
	}
	if authResp.Token == "" || authResp.User.Email != "learner@example.com" {
		t.Fatalf("unexpected auth response: %+v", authResp)
	}

	// Duplicate email rejected
	rec = doReq(t, h, http.MethodPost, "/api/auth/register", "", map[string]string{
		"email":    "learner@example.com",
		"password": "password123",
	})
	if rec.Code != http.StatusConflict {
		t.Fatalf("expected 409 for duplicate email, got %d", rec.Code)
	}

	// Login works
	rec = doReq(t, h, http.MethodPost, "/api/auth/login", "", map[string]string{
		"email":    "learner@example.com",
		"password": "password123",
	})
	if rec.Code != http.StatusOK {
		t.Fatalf("expected 200 on login, got %d", rec.Code)
	}

	token := authResp.Token

	// 2. Create category
	rec = doReq(t, h, http.MethodPost, "/api/categories", token, map[string]string{"name": "Work"})
	if rec.Code != http.StatusCreated {
		t.Fatalf("expected 201 category, got %d: %s", rec.Code, rec.Body.String())
	}
	var cat CategoryDTO
	_ = json.Unmarshal(rec.Body.Bytes(), &cat)

	// 3. Add word (with extra whitespace) and verify case-insensitive dedup
	rec = doReq(t, h, http.MethodPost, "/api/words", token, map[string]any{
		"text":       " \n serendipity \t ",
		"categoryId": cat.ID,
	})
	if rec.Code != http.StatusCreated {
		t.Fatalf("expected 201 word, got %d: %s", rec.Code, rec.Body.String())
	}
	var addResp struct {
		Status string  `json:"status"`
		Word   WordDTO `json:"word"`
	}
	_ = json.Unmarshal(rec.Body.Bytes(), &addResp)
	if addResp.Status != "added" || addResp.Word.Text != "serendipity" {
		t.Fatalf("unexpected add response: %+v", addResp)
	}

	rec = doReq(t, h, http.MethodPost, "/api/words", token, map[string]any{
		"text": "Serendipity",
	})
	if rec.Code != http.StatusOK {
		t.Fatalf("expected 200 duplicate, got %d", rec.Code)
	}
	_ = json.Unmarshal(rec.Body.Bytes(), &addResp)
	if addResp.Status != "duplicate" {
		t.Fatalf("expected duplicate status, got %s", addResp.Status)
	}

	// 4. Update familiarity
	rec = doReq(t, h, http.MethodPatch, "/api/words/"+addResp.Word.ID, token, map[string]any{
		"familiarity": "familiar",
	})
	if rec.Code != http.StatusOK {
		t.Fatalf("expected 200 patch, got %d: %s", rec.Code, rec.Body.String())
	}
	var updated WordDTO
	_ = json.Unmarshal(rec.Body.Bytes(), &updated)
	if updated.Familiarity != "familiar" {
		t.Fatalf("expected familiar, got %s", updated.Familiarity)
	}

	// 5. List words
	rec = doReq(t, h, http.MethodGet, "/api/words", token, nil)
	if rec.Code != http.StatusOK {
		t.Fatalf("expected 200 list, got %d", rec.Code)
	}
	var listResp struct {
		Words      []WordDTO     `json:"words"`
		Categories []CategoryDTO `json:"categories"`
	}
	_ = json.Unmarshal(rec.Body.Bytes(), &listResp)
	if len(listResp.Words) != 1 || len(listResp.Categories) != 1 {
		t.Fatalf("unexpected list counts: words=%d categories=%d", len(listResp.Words), len(listResp.Categories))
	}

	// 6. Delete word
	rec = doReq(t, h, http.MethodDelete, "/api/words/"+addResp.Word.ID, token, nil)
	if rec.Code != http.StatusNoContent {
		t.Fatalf("expected 204 delete, got %d", rec.Code)
	}
}
