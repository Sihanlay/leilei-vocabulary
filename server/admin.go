package main

import (
	"database/sql"
	"errors"
	"net"
	"net/http"
	"strings"
	"sync/atomic"
	"time"
)

var shanghaiZone = time.FixedZone("CST", 8*3600)

func parseAdminEmails(raw string) map[string]bool {
	out := make(map[string]bool)
	for _, part := range strings.Split(raw, ",") {
		email := strings.ToLower(strings.TrimSpace(part))
		if email != "" {
			out[email] = true
		}
	}
	return out
}

func (s *Server) isAdminUser(user AuthUser) bool {
	if user.ID == "" && user.Email == "" {
		return false
	}
	if len(s.adminEmails) > 0 {
		return s.adminEmails[strings.ToLower(strings.TrimSpace(user.Email))]
	}
	// Default: the earliest registered owner account is admin
	var ownerID string
	if err := s.db.QueryRow(`SELECT id FROM users ORDER BY created_at ASC LIMIT 1`).Scan(&ownerID); err != nil {
		return false
	}
	return ownerID != "" && ownerID == user.ID
}

func (s *Server) userPayload(user AuthUser) map[string]any {
	isAdmin := s.isAdminUser(user)
	isVIP, vipExp := s.getUserVIPInfo(user)
	return map[string]any{
		"id":           user.ID,
		"email":        user.Email,
		"isAdmin":      isAdmin,
		"isVip":        isVIP,
		"vipExpiresAt": vipExp,
	}
}

func (s *Server) requireAdmin(next http.HandlerFunc) http.HandlerFunc {
	return s.auth.requireAuth(func(w http.ResponseWriter, r *http.Request) {
		user := currentUser(r)
		if !s.isAdminUser(user) {
			writeError(w, http.StatusForbidden, "需要管理员权限")
			return
		}
		next(w, r)
	})
}

type statusRecorder struct {
	http.ResponseWriter
	status int
}

func (r *statusRecorder) WriteHeader(code int) {
	r.status = code
	r.ResponseWriter.WriteHeader(code)
}

func shouldSkipTelemetry(method, path string) bool {
	if method == http.MethodOptions {
		return true
	}
	if path == "/health" || path == "/healthz" || path == "/favicon.ico" {
		return true
	}
	if path == "/admin" || strings.HasPrefix(path, "/admin/") || strings.HasPrefix(path, "/api/admin/") {
		return true
	}
	return false
}

func classifyRouteGroup(method, path string) string {
	switch {
	case path == "/api/words" && method == http.MethodGet:
		return "同步单词本"
	case path == "/api/words" && method == http.MethodPost:
		return "收藏单词/短句"
	case strings.HasPrefix(path, "/api/words/") && strings.HasSuffix(path, "/explain"):
		return "AI 智能解析"
	case strings.HasPrefix(path, "/api/words/") && method == http.MethodPatch:
		return "标记熟悉度/分类"
	case strings.HasPrefix(path, "/api/words/") && method == http.MethodDelete:
		return "删除词条"
	case strings.HasPrefix(path, "/api/passages/") && strings.HasSuffix(path, "/analyze"):
		return "短文 AI 精读 (VIP)"
	case strings.HasPrefix(path, "/api/passages"):
		return "短文精读收集 (VIP)"
	case path == "/api/vip/redeem":
		return "VIP 兑换激活"
	case strings.HasPrefix(path, "/api/categories"):
		return "分类管理"
	case path == "/api/auth/login":
		return "用户登录"
	case path == "/api/auth/register":
		return "用户注册"
	case path == "/api/auth/me":
		return "会话校验"
	case strings.HasPrefix(path, "/api/app/"):
		return "版本检查与更新"
	default:
		return method + " " + path
	}
}

func extractClientIP(r *http.Request) string {
	if xff := r.Header.Get("X-Forwarded-For"); xff != "" {
		first := strings.TrimSpace(strings.Split(xff, ",")[0])
		if first != "" {
			return first
		}
	}
	if xri := strings.TrimSpace(r.Header.Get("X-Real-IP")); xri != "" {
		return xri
	}
	host, _, err := net.SplitHostPort(r.RemoteAddr)
	if err == nil && host != "" {
		return host
	}
	return r.RemoteAddr
}

func dayKeyCST(tsMillis int64) string {
	return time.UnixMilli(tsMillis).In(shanghaiZone).Format("2006-01-02")
}

func startOfDayCST(t time.Time) time.Time {
	local := t.In(shanghaiZone)
	return time.Date(local.Year(), local.Month(), local.Day(), 0, 0, 0, 0, shanghaiZone)
}

func (s *Server) withTelemetry(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if shouldSkipTelemetry(r.Method, r.URL.Path) {
			next.ServeHTTP(w, r)
			return
		}
		start := time.Now()
		rec := &statusRecorder{ResponseWriter: w, status: http.StatusOK}
		next.ServeHTTP(rec, r)

		nowMs := time.Now().UnixMilli()
		durMs := time.Since(start).Milliseconds()
		var userID *string
		if authHeader := r.Header.Get("Authorization"); strings.HasPrefix(authHeader, "Bearer ") {
			token := strings.TrimSpace(strings.TrimPrefix(authHeader, "Bearer "))
			if u, err := s.auth.parseToken(token); err == nil && u.ID != "" {
				uid := u.ID
				userID = &uid
			}
		}

		clientIP := extractClientIP(r)
		ua := r.UserAgent()
		if len(ua) > 180 {
			ua = ua[:180]
		}
		group := classifyRouteGroup(r.Method, r.URL.Path)
		isErr := 0
		if rec.status >= 400 {
			isErr = 1
		}
		day := dayKeyCST(nowMs)

		_, _ = s.db.Exec(
			`INSERT INTO access_logs (user_id, method, path, route_group, status_code, duration_ms, client_ip, user_agent, created_at)
			 VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)`,
			userID, r.Method, r.URL.Path, group, rec.status, durMs, clientIP, ua, nowMs,
		)
		_, _ = s.db.Exec(
			`INSERT INTO daily_stats (day, pv, errors, ai_calls, ai_errors, ai_tokens)
			 VALUES (?, 1, ?, 0, 0, 0)
			 ON CONFLICT(day) DO UPDATE SET pv = pv + 1, errors = errors + excluded.errors`,
			day, isErr,
		)

		if atomic.AddUint64(&s.logWrites, 1)%500 == 0 {
			cutoff := nowMs - int64(90*24*time.Hour/time.Millisecond)
			_, _ = s.db.Exec(`DELETE FROM access_logs WHERE created_at < ?`, cutoff)
		}
	})
}

func (s *Server) recordAICall(
	userID, wordID, wordText, model, status string,
	usage aiTokenUsage,
	durationMs int64,
	errMsg string,
) {
	nowMs := time.Now().UnixMilli()
	day := dayKeyCST(nowMs)
	if len(wordText) > 240 {
		wordText = wordText[:240]
	}
	isErr := 0
	if status == "error" {
		isErr = 1
	}
	_, _ = s.db.Exec(
		`INSERT INTO ai_call_logs (user_id, word_id, word_text, model, status, prompt_tokens, completion_tokens, total_tokens, duration_ms, error_message, created_at)
		 VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
		userID, wordID, wordText, model, status, usage.PromptTokens, usage.CompletionTokens, usage.TotalTokens, durationMs, errMsg, nowMs,
	)
	_, _ = s.db.Exec(
		`INSERT INTO daily_stats (day, pv, errors, ai_calls, ai_errors, ai_tokens)
		 VALUES (?, 0, 0, 1, ?, ?)
		 ON CONFLICT(day) DO UPDATE SET
		   ai_calls = ai_calls + 1,
		   ai_errors = ai_errors + excluded.ai_errors,
		   ai_tokens = ai_tokens + excluded.ai_tokens`,
		day, isErr, usage.TotalTokens,
	)
}

type adminOverviewDTO struct {
	TotalUsers        int   `json:"totalUsers"`
	VIPUsers          int   `json:"vipUsers"`
	ActiveUsersToday  int   `json:"activeUsersToday"`
	ActiveUsers7d     int   `json:"activeUsers7d"`
	NewUsers7d        int   `json:"newUsers7d"`
	TotalWords        int   `json:"totalWords"`
	ExplainedWords    int   `json:"explainedWords"`
	FamiliarWords     int   `json:"familiarWords"`
	TotalPassages     int   `json:"totalPassages"`
	TotalVisits       int64 `json:"totalVisits"`
	TodayVisits       int64 `json:"todayVisits"`
	Visits7d          int64 `json:"visits7d"`
	TodayUniqueIPs    int   `json:"todayUniqueIps"`
	TotalErrors       int64 `json:"totalErrors"`
	TotalAICalls      int64 `json:"totalAiCalls"`
	TodayAICalls      int64 `json:"todayAiCalls"`
	AICalls7d         int64 `json:"aiCalls7d"`
	TotalAIErrors     int64 `json:"totalAiErrors"`
	TotalAITokens     int64 `json:"totalAiTokens"`
	TodayAITokens     int64 `json:"todayAiTokens"`
	AvgAIDurationMs   int64 `json:"avgAiDurationMs"`
	GeneratedAtMillis int64 `json:"generatedAt"`
}

type adminDailyPointDTO struct {
	Day        string `json:"day"`
	PV         int64  `json:"pv"`
	UV         int    `json:"uv"`
	ActiveUser int    `json:"activeUsers"`
	AICalls    int64  `json:"aiCalls"`
	AITokens   int64  `json:"aiTokens"`
	Errors     int64  `json:"errors"`
}

type adminUserStatDTO struct {
	ID             string `json:"id"`
	Email          string `json:"email"`
	IsAdmin        bool   `json:"isAdmin"`
	IsVIP          bool   `json:"isVip"`
	VIPExpiresAt   int64  `json:"vipExpiresAt"`
	CreatedAt      int64  `json:"createdAt"`
	LastActiveAt   int64  `json:"lastActiveAt"`
	LastIP         string `json:"lastIp"`
	WordCount      int    `json:"wordCount"`
	ExplainedCount int    `json:"explainedCount"`
	FamiliarCount  int    `json:"familiarCount"`
	PassageCount   int    `json:"passageCount"`
	VisitCount     int64  `json:"visitCount"`
	AICallCount    int64  `json:"aiCallCount"`
	AITokenCount   int64  `json:"aiTokenCount"`
}

type adminRouteStatDTO struct {
	RouteGroup string `json:"routeGroup"`
	Requests   int64  `json:"requests"`
	Errors     int64  `json:"errors"`
	AvgMs      int64  `json:"avgMs"`
}

type adminAICallDTO struct {
	ID               int64  `json:"id"`
	UserEmail        string `json:"userEmail"`
	WordText         string `json:"wordText"`
	Model            string `json:"model"`
	Status           string `json:"status"`
	PromptTokens     int    `json:"promptTokens"`
	CompletionTokens int    `json:"completionTokens"`
	TotalTokens      int    `json:"totalTokens"`
	DurationMs       int64  `json:"durationMs"`
	ErrorMessage     string `json:"errorMessage"`
	CreatedAt        int64  `json:"createdAt"`
}

type adminAccessLogDTO struct {
	ID         int64  `json:"id"`
	UserEmail  string `json:"userEmail"`
	Method     string `json:"method"`
	Path       string `json:"path"`
	RouteGroup string `json:"routeGroup"`
	StatusCode int    `json:"statusCode"`
	DurationMs int64  `json:"durationMs"`
	ClientIP   string `json:"clientIp"`
	CreatedAt  int64  `json:"createdAt"`
}

func (s *Server) handleAdminDashboard(w http.ResponseWriter, r *http.Request) {
	now := time.Now()
	todayStart := startOfDayCST(now).UnixMilli()
	sevenDaysStart := startOfDayCST(now.AddDate(0, 0, -6)).UnixMilli()
	fourteenDaysStart := startOfDayCST(now.AddDate(0, 0, -13)).UnixMilli()
	todayKey := dayKeyCST(now.UnixMilli())
	sevenDayKey := dayKeyCST(sevenDaysStart)

	var ov adminOverviewDTO
	ov.GeneratedAtMillis = now.UnixMilli()

	_ = s.db.QueryRow(`SELECT COUNT(*) FROM users`).Scan(&ov.TotalUsers)
	_ = s.db.QueryRow(`SELECT COUNT(*) FROM users WHERE is_vip = 1 AND (vip_expires_at = 0 OR vip_expires_at > ?)`, now.UnixMilli()).Scan(&ov.VIPUsers)
	_ = s.db.QueryRow(`SELECT COUNT(*) FROM passages`).Scan(&ov.TotalPassages)
	_ = s.db.QueryRow(`SELECT COUNT(*) FROM users WHERE created_at >= ?`, sevenDaysStart).Scan(&ov.NewUsers7d)
	_ = s.db.QueryRow(`
		SELECT COUNT(*),
		       COALESCE(SUM(CASE WHEN explanation_json IS NOT NULL AND explanation_json != '' THEN 1 ELSE 0 END), 0),
		       COALESCE(SUM(CASE WHEN familiarity = 'familiar' THEN 1 ELSE 0 END), 0)
		FROM words
	`).Scan(&ov.TotalWords, &ov.ExplainedWords, &ov.FamiliarWords)

	_ = s.db.QueryRow(`
		SELECT COALESCE(SUM(pv), 0),
		       COALESCE(SUM(errors), 0),
		       COALESCE(SUM(ai_calls), 0),
		       COALESCE(SUM(ai_errors), 0),
		       COALESCE(SUM(ai_tokens), 0)
		FROM daily_stats
	`).Scan(&ov.TotalVisits, &ov.TotalErrors, &ov.TotalAICalls, &ov.TotalAIErrors, &ov.TotalAITokens)

	_ = s.db.QueryRow(`
		SELECT COALESCE(pv, 0), COALESCE(ai_calls, 0), COALESCE(ai_tokens, 0)
		FROM daily_stats WHERE day = ?
	`, todayKey).Scan(&ov.TodayVisits, &ov.TodayAICalls, &ov.TodayAITokens)

	_ = s.db.QueryRow(`
		SELECT COALESCE(SUM(pv), 0), COALESCE(SUM(ai_calls), 0)
		FROM daily_stats WHERE day >= ?
	`, sevenDayKey).Scan(&ov.Visits7d, &ov.AICalls7d)

	_ = s.db.QueryRow(`
		SELECT COUNT(DISTINCT client_ip), COUNT(DISTINCT user_id)
		FROM access_logs WHERE created_at >= ?
	`, todayStart).Scan(&ov.TodayUniqueIPs, &ov.ActiveUsersToday)

	_ = s.db.QueryRow(`
		SELECT COUNT(DISTINCT user_id)
		FROM access_logs WHERE created_at >= ? AND user_id IS NOT NULL
	`, sevenDaysStart).Scan(&ov.ActiveUsers7d)

	_ = s.db.QueryRow(`
		SELECT COALESCE(CAST(AVG(duration_ms) AS INTEGER), 0)
		FROM ai_call_logs WHERE status = 'success' AND duration_ms > 0
	`).Scan(&ov.AvgAIDurationMs)

	// Build 14-day continuous daily trend
	dailyMap := make(map[string]*adminDailyPointDTO, 14)
	dailyList := make([]adminDailyPointDTO, 0, 14)
	for i := 13; i >= 0; i-- {
		d := dayKeyCST(startOfDayCST(now.AddDate(0, 0, -i)).UnixMilli())
		pt := adminDailyPointDTO{Day: d}
		dailyList = append(dailyList, pt)
	}
	for i := range dailyList {
		dailyMap[dailyList[i].Day] = &dailyList[i]
	}

	if rows, err := s.db.Query(`
		SELECT day, pv, errors, ai_calls, ai_tokens
		FROM daily_stats WHERE day >= ?
	`, dayKeyCST(fourteenDaysStart)); err == nil {
		for rows.Next() {
			var d string
			var pv, errs, aiC, aiT int64
			if rows.Scan(&d, &pv, &errs, &aiC, &aiT) == nil {
				if pt, ok := dailyMap[d]; ok {
					pt.PV = pv
					pt.Errors = errs
					pt.AICalls = aiC
					pt.AITokens = aiT
				}
			}
		}
		rows.Close()
	}

	if rows, err := s.db.Query(`
		SELECT strftime('%Y-%m-%d', (created_at / 1000) + 28800, 'unixepoch') AS d,
		       COUNT(DISTINCT client_ip),
		       COUNT(DISTINCT user_id)
		FROM access_logs
		WHERE created_at >= ?
		GROUP BY d
	`, fourteenDaysStart); err == nil {
		for rows.Next() {
			var d string
			var uv, au int
			if rows.Scan(&d, &uv, &au) == nil {
				if pt, ok := dailyMap[d]; ok {
					pt.UV = uv
					pt.ActiveUser = au
				}
			}
		}
		rows.Close()
	}

	// Users list with word, passage, VIP, visit, and AI metrics
	users := make([]adminUserStatDTO, 0)
	if rows, err := s.db.Query(`
		SELECT u.id,
		       u.email,
		       u.created_at,
		       COALESCE(u.is_vip, 0),
		       COALESCE(u.vip_expires_at, 0),
		       COALESCE(w.word_cnt, 0),
		       COALESCE(w.exp_cnt, 0),
		       COALESCE(w.fam_cnt, 0),
		       COALESCE(p.passage_cnt, 0),
		       MAX(u.created_at, COALESCE(w.last_word_at, 0), COALESCE(p.last_passage_at, 0), COALESCE(a.last_visit_at, 0)) AS last_active,
		       COALESCE(a.visit_cnt, 0),
		       COALESCE(a.last_ip, ''),
		       COALESCE(ai.ai_cnt, 0),
		       COALESCE(ai.ai_tok, 0)
		FROM users u
		LEFT JOIN (
			SELECT user_id,
			       COUNT(*) AS word_cnt,
			       SUM(CASE WHEN explanation_json IS NOT NULL AND explanation_json != '' THEN 1 ELSE 0 END) AS exp_cnt,
			       SUM(CASE WHEN familiarity = 'familiar' THEN 1 ELSE 0 END) AS fam_cnt,
			       MAX(updated_at) AS last_word_at
			FROM words GROUP BY user_id
		) w ON w.user_id = u.id
		LEFT JOIN (
			SELECT user_id,
			       COUNT(*) AS passage_cnt,
			       MAX(updated_at) AS last_passage_at
			FROM passages GROUP BY user_id
		) p ON p.user_id = u.id
		LEFT JOIN (
			SELECT user_id,
			       COUNT(*) AS visit_cnt,
			       MAX(created_at) AS last_visit_at,
			       (SELECT al2.client_ip FROM access_logs al2 WHERE al2.user_id = access_logs.user_id ORDER BY al2.id DESC LIMIT 1) AS last_ip
			FROM access_logs WHERE user_id IS NOT NULL GROUP BY user_id
		) a ON a.user_id = u.id
		LEFT JOIN (
			SELECT user_id,
			       COUNT(*) AS ai_cnt,
			       COALESCE(SUM(total_tokens), 0) AS ai_tok
			FROM ai_call_logs GROUP BY user_id
		) ai ON ai.user_id = u.id
		ORDER BY last_active DESC
	`); err == nil {
		nowMs := now.UnixMilli()
		type rawUserFlag struct {
			rawVIP int
		}
		rawFlags := make([]int, 0)
		for rows.Next() {
			var item adminUserStatDTO
			var rawVIP int
			if rows.Scan(
				&item.ID,
				&item.Email,
				&item.CreatedAt,
				&rawVIP,
				&item.VIPExpiresAt,
				&item.WordCount,
				&item.ExplainedCount,
				&item.FamiliarCount,
				&item.PassageCount,
				&item.LastActiveAt,
				&item.VisitCount,
				&item.LastIP,
				&item.AICallCount,
				&item.AITokenCount,
			) == nil {
				users = append(users, item)
				rawFlags = append(rawFlags, rawVIP)
			}
		}
		rows.Close()
		for i := range users {
			users[i].IsAdmin = s.isAdminUser(AuthUser{ID: users[i].ID, Email: users[i].Email})
			users[i].IsVIP = users[i].IsAdmin || (rawFlags[i] == 1 && (users[i].VIPExpiresAt == 0 || users[i].VIPExpiresAt > nowMs))
		}
	}

	// Route group breakdown (last 30 days)
	routes := make([]adminRouteStatDTO, 0)
	thirtyDaysStart := startOfDayCST(now.AddDate(0, 0, -29)).UnixMilli()
	if rows, err := s.db.Query(`
		SELECT route_group,
		       COUNT(*) AS reqs,
		       COALESCE(SUM(CASE WHEN status_code >= 400 THEN 1 ELSE 0 END), 0) AS errs,
		       COALESCE(CAST(AVG(duration_ms) AS INTEGER), 0) AS avg_ms
		FROM access_logs
		WHERE created_at >= ?
		GROUP BY route_group
		ORDER BY reqs DESC
		LIMIT 12
	`, thirtyDaysStart); err == nil {
		for rows.Next() {
			var rt adminRouteStatDTO
			if rows.Scan(&rt.RouteGroup, &rt.Requests, &rt.Errors, &rt.AvgMs) == nil {
				routes = append(routes, rt)
			}
		}
		rows.Close()
	}

	// Recent AI invocations
	recentAI := make([]adminAICallDTO, 0)
	if rows, err := s.db.Query(`
		SELECT l.id,
		       COALESCE(u.email, l.user_id),
		       l.word_text,
		       l.model,
		       l.status,
		       l.prompt_tokens,
		       l.completion_tokens,
		       l.total_tokens,
		       l.duration_ms,
		       l.error_message,
		       l.created_at
		FROM ai_call_logs l
		LEFT JOIN users u ON u.id = l.user_id
		ORDER BY l.created_at DESC, l.id DESC
		LIMIT 40
	`); err == nil {
		for rows.Next() {
			var rec adminAICallDTO
			if rows.Scan(
				&rec.ID,
				&rec.UserEmail,
				&rec.WordText,
				&rec.Model,
				&rec.Status,
				&rec.PromptTokens,
				&rec.CompletionTokens,
				&rec.TotalTokens,
				&rec.DurationMs,
				&rec.ErrorMessage,
				&rec.CreatedAt,
			) == nil {
				recentAI = append(recentAI, rec)
			}
		}
		rows.Close()
	}

	// Recent API access stream
	recentAccess := make([]adminAccessLogDTO, 0)
	if rows, err := s.db.Query(`
		SELECT l.id,
		       COALESCE(u.email, '匿名访客'),
		       l.method,
		       l.path,
		       l.route_group,
		       l.status_code,
		       l.duration_ms,
		       l.client_ip,
		       l.created_at
		FROM access_logs l
		LEFT JOIN users u ON u.id = l.user_id
		ORDER BY l.id DESC
		LIMIT 40
	`); err == nil {
		for rows.Next() {
			var al adminAccessLogDTO
			if rows.Scan(
				&al.ID,
				&al.UserEmail,
				&al.Method,
				&al.Path,
				&al.RouteGroup,
				&al.StatusCode,
				&al.DurationMs,
				&al.ClientIP,
				&al.CreatedAt,
			) == nil {
				recentAccess = append(recentAccess, al)
			}
		}
		rows.Close()
	}

	modelName := s.aiModel
	if modelName == "" {
		modelName = defaultAIModel
	}

	writeJSON(w, http.StatusOK, map[string]any{
		"overview":     ov,
		"aiModel":      modelName,
		"aiConfigured": s.aiAPIKey != "",
		"dailyTrend":   dailyList,
		"users":        users,
		"routes":       routes,
		"recentAi":     recentAI,
		"recentAccess": recentAccess,
		"vipCodes":     s.listRecentVIPCodes(30),
	})
}

func (s *Server) handleAdminUserDetail(w http.ResponseWriter, r *http.Request) {
	targetID := r.PathValue("id")
	var email string
	var createdAt int64
	err := s.db.QueryRow(`SELECT email, created_at FROM users WHERE id = ?`, targetID).Scan(&email, &createdAt)
	if errors.Is(err, sql.ErrNoRows) {
		writeError(w, http.StatusNotFound, "用户不存在")
		return
	}
	if err != nil {
		writeError(w, http.StatusInternalServerError, "查询用户失败")
		return
	}

	type briefWord struct {
		ID           string `json:"id"`
		Text         string `json:"text"`
		Familiarity  string `json:"familiarity"`
		HasExplained bool   `json:"hasExplained"`
		CreatedAt    int64  `json:"createdAt"`
	}
	recentWords := make([]briefWord, 0)
	if rows, err := s.db.Query(`
		SELECT id, text, familiarity, (explanation_json IS NOT NULL AND explanation_json != ''), created_at
		FROM words WHERE user_id = ? ORDER BY created_at DESC LIMIT 30
	`, targetID); err == nil {
		for rows.Next() {
			var bw briefWord
			if rows.Scan(&bw.ID, &bw.Text, &bw.Familiarity, &bw.HasExplained, &bw.CreatedAt) == nil {
				recentWords = append(recentWords, bw)
			}
		}
		rows.Close()
	}

	categories, _ := s.listCategoriesForUser(targetID)

	writeJSON(w, http.StatusOK, map[string]any{
		"id":          targetID,
		"email":       email,
		"isAdmin":     s.isAdminUser(AuthUser{ID: targetID, Email: email}),
		"createdAt":   createdAt,
		"categories":  categories,
		"recentWords": recentWords,
	})
}
