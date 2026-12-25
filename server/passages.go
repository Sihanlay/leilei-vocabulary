package main

import (
	"bytes"
	"crypto/rand"
	"database/sql"
	"encoding/json"
	"errors"
	"io"
	"net/http"
	"strings"
	"time"
	"unicode/utf8"
)

type PassagePhraseItem struct {
	Phrase  string `json:"phrase"`
	Meaning string `json:"meaning"`
	Note    string `json:"note"`
}

type PassageGrammarItem struct {
	Sentence    string `json:"sentence"`
	Explanation string `json:"explanation"`
}

type PassageAnalysis struct {
	Summary       string               `json:"summary"`
	Translation   string               `json:"translation"`
	KeyPhrases    []PassagePhraseItem  `json:"keyPhrases"`
	GrammarPoints []PassageGrammarItem `json:"grammarPoints"`
}

type PassageDTO struct {
	ID        string           `json:"id"`
	Title     string           `json:"title"`
	Content   string           `json:"content"`
	Source    string           `json:"source"`
	Note      string           `json:"note"`
	Analysis  *PassageAnalysis `json:"analysis"`
	CreatedAt int64            `json:"createdAt"`
	UpdatedAt int64            `json:"updatedAt"`
}

type VIPCodeDTO struct {
	Code          string `json:"code"`
	Days          int    `json:"days"`
	UsedByEmail   string `json:"usedByEmail"`
	UsedAt        int64  `json:"usedAt"`
	CreatedAt     int64  `json:"createdAt"`
}

func (s *Server) getUserVIPInfo(user AuthUser) (bool, int64) {
	if user.ID == "" {
		return false, 0
	}
	if s.isAdminUser(user) {
		return true, 0
	}
	var rawVIP int
	var expiresAt int64
	if err := s.db.QueryRow(
		`SELECT COALESCE(is_vip, 0), COALESCE(vip_expires_at, 0) FROM users WHERE id = ?`,
		user.ID,
	).Scan(&rawVIP, &expiresAt); err != nil {
		return false, 0
	}
	nowMs := time.Now().UnixMilli()
	active := rawVIP == 1 && (expiresAt == 0 || expiresAt > nowMs)
	return active, expiresAt
}

func (s *Server) requireVIP(next http.HandlerFunc) http.HandlerFunc {
	return s.auth.requireAuth(func(w http.ResponseWriter, r *http.Request) {
		user := currentUser(r)
		if isVIP, _ := s.getUserVIPInfo(user); !isVIP {
			writeJSON(w, http.StatusForbidden, map[string]string{
				"error": "短语/短文精读收集为 VIP 专属功能，请先开通或兑换 VIP",
				"code":  "VIP_REQUIRED",
			})
			return
		}
		next(w, r)
	})
}

func generateVIPCode() string {
	const alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
	b := make([]byte, 8)
	_, _ = rand.Read(b)
	for i := range b {
		b[i] = alphabet[int(b[i])%len(alphabet)]
	}
	return "VIP-" + string(b[:4]) + "-" + string(b[4:])
}

func (s *Server) handleAdminSetUserVIP(w http.ResponseWriter, r *http.Request) {
	targetID := r.PathValue("id")
	var req struct {
		IsVIP bool `json:"isVip"`
		Days  int  `json:"days"`
	}
	if err := decodeJSON(r, &req); err != nil {
		writeError(w, http.StatusBadRequest, "请求格式错误")
		return
	}

	rawVIP := 0
	var expiresAt int64
	if req.IsVIP {
		rawVIP = 1
		if req.Days > 0 {
			expiresAt = time.Now().Add(time.Duration(req.Days) * 24 * time.Hour).UnixMilli()
		}
	}

	res, err := s.db.Exec(
		`UPDATE users SET is_vip = ?, vip_expires_at = ? WHERE id = ?`,
		rawVIP, expiresAt, targetID,
	)
	if err != nil {
		writeError(w, http.StatusInternalServerError, "更新 VIP 状态失败")
		return
	}
	if n, _ := res.RowsAffected(); n == 0 {
		writeError(w, http.StatusNotFound, "用户不存在")
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"id":           targetID,
		"isVip":        req.IsVIP,
		"vipExpiresAt": expiresAt,
	})
}

func (s *Server) handleAdminCreateVIPCode(w http.ResponseWriter, r *http.Request) {
	var req struct {
		Days  int `json:"days"`
		Count int `json:"count"`
	}
	_ = decodeJSON(r, &req)
	if req.Count <= 0 {
		req.Count = 1
	}
	if req.Count > 20 {
		req.Count = 20
	}
	if req.Days < 0 {
		req.Days = 0
	}

	nowMs := time.Now().UnixMilli()
	created := make([]VIPCodeDTO, 0, req.Count)
	for i := 0; i < req.Count; i++ {
		code := generateVIPCode()
		if _, err := s.db.Exec(
			`INSERT INTO vip_codes (code, days, created_at) VALUES (?, ?, ?)`,
			code, req.Days, nowMs,
		); err == nil {
			created = append(created, VIPCodeDTO{
				Code:      code,
				Days:      req.Days,
				CreatedAt: nowMs,
			})
		}
	}
	writeJSON(w, http.StatusCreated, map[string]any{"codes": created})
}

func (s *Server) listRecentVIPCodes(limit int) []VIPCodeDTO {
	out := make([]VIPCodeDTO, 0)
	rows, err := s.db.Query(`
		SELECT c.code, c.days, COALESCE(u.email, ''), c.used_at, c.created_at
		FROM vip_codes c
		LEFT JOIN users u ON u.id = c.used_by
		ORDER BY c.created_at DESC
		LIMIT ?
	`, limit)
	if err != nil {
		return out
	}
	defer rows.Close()
	for rows.Next() {
		var item VIPCodeDTO
		if rows.Scan(&item.Code, &item.Days, &item.UsedByEmail, &item.UsedAt, &item.CreatedAt) == nil {
			out = append(out, item)
		}
	}
	return out
}

func (s *Server) handleRedeemVIPCode(w http.ResponseWriter, r *http.Request) {
	user := currentUser(r)
	var req struct {
		Code string `json:"code"`
	}
	if err := decodeJSON(r, &req); err != nil {
		writeError(w, http.StatusBadRequest, "请求格式错误")
		return
	}
	code := strings.ToUpper(strings.TrimSpace(req.Code))
	if code == "" {
		writeError(w, http.StatusBadRequest, "请输入 VIP 兑换码")
		return
	}

	var days int
	var usedBy sql.NullString
	err := s.db.QueryRow(`SELECT days, used_by FROM vip_codes WHERE code = ?`, code).Scan(&days, &usedBy)
	if errors.Is(err, sql.ErrNoRows) {
		writeError(w, http.StatusNotFound, "兑换码无效，请核对后重试")
		return
	}
	if err != nil {
		writeError(w, http.StatusInternalServerError, "校验兑换码失败")
		return
	}
	if usedBy.Valid && usedBy.String != "" {
		writeError(w, http.StatusConflict, "该兑换码已被使用")
		return
	}

	nowMs := time.Now().UnixMilli()
	var currentExp int64
	_ = s.db.QueryRow(`SELECT COALESCE(vip_expires_at, 0) FROM users WHERE id = ?`, user.ID).Scan(&currentExp)

	var newExp int64
	if days == 0 {
		newExp = 0
	} else {
		base := nowMs
		if currentExp > nowMs {
			base = currentExp
		}
		newExp = base + int64(days)*24*3600*1000
	}

	res, err := s.db.Exec(
		`UPDATE vip_codes SET used_by = ?, used_at = ? WHERE code = ? AND (used_by IS NULL OR used_by = '')`,
		user.ID, nowMs, code,
	)
	if err != nil {
		writeError(w, http.StatusInternalServerError, "激活兑换码失败")
		return
	}
	if n, _ := res.RowsAffected(); n == 0 {
		writeError(w, http.StatusConflict, "该兑换码已被使用")
		return
	}

	_, _ = s.db.Exec(`UPDATE users SET is_vip = 1, vip_expires_at = ? WHERE id = ?`, newExp, user.ID)
	writeJSON(w, http.StatusOK, map[string]any{
		"status": "activated",
		"user":   s.userPayload(user),
	})
}

func derivePassageTitle(rawTitle, content string) string {
	t := strings.TrimSpace(rawTitle)
	if t != "" {
		return truncateRunes(strings.Join(strings.Fields(t), " "), 80)
	}
	for _, line := range strings.Split(content, "\n") {
		clean := strings.TrimSpace(line)
		if clean != "" {
			return truncateRunes(strings.Join(strings.Fields(clean), " "), 54)
		}
	}
	return "未命名短文"
}

func truncateRunes(s string, maxRunes int) string {
	if utf8.RuneCountInString(s) <= maxRunes {
		return s
	}
	runes := []rune(s)
	return string(runes[:maxRunes]) + "…"
}

func (s *Server) handleListPassages(w http.ResponseWriter, r *http.Request) {
	user := currentUser(r)
	isVIP, vipExp := s.getUserVIPInfo(user)

	rows, err := s.db.Query(`
		SELECT id, title, content, source, note, analysis_json, created_at, updated_at
		FROM passages
		WHERE user_id = ?
		ORDER BY created_at DESC
	`, user.ID)
	if err != nil {
		writeError(w, http.StatusInternalServerError, "读取短文列表失败")
		return
	}
	defer rows.Close()

	list := make([]PassageDTO, 0)
	for rows.Next() {
		p, err := scanPassage(rows)
		if err == nil {
			list = append(list, p)
		}
	}

	writeJSON(w, http.StatusOK, map[string]any{
		"passages":     list,
		"isVip":        isVIP,
		"vipExpiresAt": vipExp,
	})
}

func (s *Server) handleAddPassage(w http.ResponseWriter, r *http.Request) {
	user := currentUser(r)
	var req struct {
		Title   string `json:"title"`
		Content string `json:"content"`
		Source  string `json:"source"`
		Note    string `json:"note"`
	}
	if err := decodeJSON(r, &req); err != nil {
		writeError(w, http.StatusBadRequest, "请求格式错误")
		return
	}
	content := strings.TrimSpace(req.Content)
	if content == "" {
		writeError(w, http.StatusBadRequest, "请输入要收藏的短语或文章内容")
		return
	}
	if len(content) > 60000 {
		content = truncateRunes(content, 20000)
	}

	// Avoid accidental double-tap duplicates
	var existingID string
	if err := s.db.QueryRow(
		`SELECT id FROM passages WHERE user_id = ? AND content = ? LIMIT 1`,
		user.ID, content,
	).Scan(&existingID); err == nil && existingID != "" {
		if existing, err := s.findPassageByID(user.ID, existingID); err == nil {
			writeJSON(w, http.StatusOK, map[string]any{
				"status":  "duplicate",
				"passage": existing,
			})
			return
		}
	}

	nowMs := time.Now().UnixMilli()
	p := PassageDTO{
		ID:        newUUID(),
		Title:     derivePassageTitle(req.Title, content),
		Content:   content,
		Source:    truncateRunes(strings.TrimSpace(req.Source), 120),
		Note:      strings.TrimSpace(req.Note),
		CreatedAt: nowMs,
		UpdatedAt: nowMs,
	}
	_, err := s.db.Exec(`
		INSERT INTO passages (id, user_id, title, content, source, note, created_at, updated_at)
		VALUES (?, ?, ?, ?, ?, ?, ?, ?)
	`, p.ID, user.ID, p.Title, p.Content, p.Source, p.Note, p.CreatedAt, p.UpdatedAt)
	if err != nil {
		writeError(w, http.StatusInternalServerError, "保存短文失败")
		return
	}
	writeJSON(w, http.StatusCreated, map[string]any{
		"status":  "added",
		"passage": p,
	})
}

func (s *Server) handleUpdatePassage(w http.ResponseWriter, r *http.Request) {
	user := currentUser(r)
	passageID := r.PathValue("id")
	var req struct {
		Title    *string          `json:"title"`
		Content  *string          `json:"content"`
		Note     *string          `json:"note"`
		Analysis *PassageAnalysis `json:"analysis"`
	}
	if err := decodeJSON(r, &req); err != nil {
		writeError(w, http.StatusBadRequest, "请求格式错误")
		return
	}

	p, err := s.findPassageByID(user.ID, passageID)
	if errors.Is(err, sql.ErrNoRows) {
		writeError(w, http.StatusNotFound, "短文不存在")
		return
	}
	if err != nil {
		writeError(w, http.StatusInternalServerError, "读取短文失败")
		return
	}

	if req.Content != nil {
		trimmed := strings.TrimSpace(*req.Content)
		if trimmed == "" {
			writeError(w, http.StatusBadRequest, "短文内容不能为空")
			return
		}
		p.Content = trimmed
	}
	if req.Title != nil {
		p.Title = derivePassageTitle(*req.Title, p.Content)
	}
	if req.Note != nil {
		p.Note = strings.TrimSpace(*req.Note)
	}
	if req.Analysis != nil {
		p.Analysis = req.Analysis
	}

	var analysisStr *string
	if p.Analysis != nil {
		raw, _ := json.Marshal(p.Analysis)
		str := string(raw)
		analysisStr = &str
	}

	p.UpdatedAt = time.Now().UnixMilli()
	_, err = s.db.Exec(`
		UPDATE passages
		SET title = ?, content = ?, note = ?, analysis_json = ?, updated_at = ?
		WHERE id = ? AND user_id = ?
	`, p.Title, p.Content, p.Note, analysisStr, p.UpdatedAt, p.ID, user.ID)
	if err != nil {
		writeError(w, http.StatusInternalServerError, "更新短文失败")
		return
	}
	writeJSON(w, http.StatusOK, p)
}

func (s *Server) handleDeletePassage(w http.ResponseWriter, r *http.Request) {
	user := currentUser(r)
	passageID := r.PathValue("id")
	res, err := s.db.Exec(`DELETE FROM passages WHERE id = ? AND user_id = ?`, passageID, user.ID)
	if err != nil {
		writeError(w, http.StatusInternalServerError, "删除短文失败")
		return
	}
	if n, _ := res.RowsAffected(); n == 0 {
		writeError(w, http.StatusNotFound, "短文不存在")
		return
	}
	w.WriteHeader(http.StatusNoContent)
}

func (s *Server) handleAnalyzePassage(w http.ResponseWriter, r *http.Request) {
	user := currentUser(r)
	passageID := r.PathValue("id")
	force := r.URL.Query().Get("force") == "1" || r.URL.Query().Get("force") == "true"

	p, err := s.findPassageByID(user.ID, passageID)
	if errors.Is(err, sql.ErrNoRows) {
		writeError(w, http.StatusNotFound, "短文不存在")
		return
	}
	if err != nil {
		writeError(w, http.StatusInternalServerError, "读取短文失败")
		return
	}
	if p.Analysis != nil && !force {
		writeJSON(w, http.StatusOK, p)
		return
	}
	if s.aiEndpoint == "" || s.aiAPIKey == "" {
		writeError(w, http.StatusServiceUnavailable, "服务尚未配置 AI 网关密钥（AI_GATEWAY_TOKEN）")
		return
	}

	start := time.Now()
	analysis, usage, err := s.requestPassageAnalysis(p.Content)
	durMs := time.Since(start).Milliseconds()
	modelName := s.aiModel
	if modelName == "" {
		modelName = defaultAIModel
	}
	label := "[短文] " + p.Title
	if err != nil {
		s.recordAICall(user.ID, p.ID, label, modelName, "error", aiTokenUsage{}, durMs, err.Error())
		writeError(w, http.StatusBadGateway, err.Error())
		return
	}
	s.recordAICall(user.ID, p.ID, label, modelName, "success", usage, durMs, "")

	raw, _ := json.Marshal(analysis)
	rawStr := string(raw)
	p.Analysis = analysis
	p.UpdatedAt = time.Now().UnixMilli()
	if _, err := s.db.Exec(
		`UPDATE passages SET analysis_json = ?, updated_at = ? WHERE id = ? AND user_id = ?`,
		rawStr, p.UpdatedAt, p.ID, user.ID,
	); err != nil {
		writeError(w, http.StatusInternalServerError, "保存短文解析结果失败")
		return
	}
	writeJSON(w, http.StatusOK, p)
}

func (s *Server) requestPassageAnalysis(content string) (*PassageAnalysis, aiTokenUsage, error) {
	var usage aiTokenUsage
	endpoint := s.aiEndpoint
	if endpoint == "" {
		endpoint = defaultAIEndpoint
	}
	model := s.aiModel
	if model == "" {
		model = defaultAIModel
	}

	excerpt := content
	if utf8.RuneCountInString(excerpt) > 8000 {
		excerpt = string([]rune(excerpt)[:8000])
	}

	systemPrompt := `You are an expert bilingual English reading tutor for Chinese-speaking learners. Analyze the user's English passage, article, or phrase collection and return ONLY a valid JSON object matching this exact schema:
{
  "summary": "1-2 sentences summarizing the core idea in Simplified Chinese",
  "translation": "Natural, accurate full Simplified Chinese translation preserving paragraph breaks with \\n\\n",
  "keyPhrases": [
    {"phrase": "idiom, collocation, or key vocabulary from the text", "meaning": "Simplified Chinese meaning in context", "note": "Brief usage or nuance tip in Simplified Chinese"}
  ],
  "grammarPoints": [
    {"sentence": "Notable or complex sentence from the text", "explanation": "Clear clause/structure/grammar breakdown in Simplified Chinese"}
  ]
}
Extract 3 to 10 high-value keyPhrases and 1 to 5 grammarPoints depending on passage length. Output pure JSON without markdown fences.`

	payload := map[string]any{
		"model":      model,
		"max_tokens": 4096,
		"messages": []map[string]string{
			{"role": "system", "content": systemPrompt},
			{"role": "user", "content": excerpt},
		},
	}
	bodyBytes, _ := json.Marshal(payload)
	req, err := http.NewRequest(http.MethodPost, endpoint, bytes.NewReader(bodyBytes))
	if err != nil {
		return nil, usage, errors.New("AI 请求地址无效")
	}
	req.Header.Set("Authorization", "Bearer "+s.aiAPIKey)
	req.Header.Set("Content-Type", "application/json")

	client := &http.Client{Timeout: 95 * time.Second}
	resp, err := client.Do(req)
	if err != nil {
		return nil, usage, errors.New("连接 AI 服务失败")
	}
	defer resp.Body.Close()
	respBytes, _ := io.ReadAll(io.LimitReader(resp.Body, 2<<20))
	if resp.StatusCode < 200 || resp.StatusCode >= 300 {
		return nil, usage, errors.New("AI 服务返回错误状态")
	}

	var openAIResp struct {
		Choices []struct {
			Message struct {
				Content string `json:"content"`
			} `json:"message"`
		} `json:"choices"`
		Content []struct {
			Type string `json:"type"`
			Text string `json:"text"`
		} `json:"content"`
		Usage struct {
			PromptTokens     int `json:"prompt_tokens"`
			CompletionTokens int `json:"completion_tokens"`
			TotalTokens      int `json:"total_tokens"`
			InputTokens      int `json:"input_tokens"`
			OutputTokens     int `json:"output_tokens"`
		} `json:"usage"`
	}
	if err := json.Unmarshal(respBytes, &openAIResp); err != nil {
		return nil, usage, errors.New("无法解析 AI 服务响应")
	}
	usage.PromptTokens = openAIResp.Usage.PromptTokens
	if usage.PromptTokens == 0 {
		usage.PromptTokens = openAIResp.Usage.InputTokens
	}
	usage.CompletionTokens = openAIResp.Usage.CompletionTokens
	if usage.CompletionTokens == 0 {
		usage.CompletionTokens = openAIResp.Usage.OutputTokens
	}
	usage.TotalTokens = openAIResp.Usage.TotalTokens
	if usage.TotalTokens == 0 {
		usage.TotalTokens = usage.PromptTokens + usage.CompletionTokens
	}

	var rawText string
	if len(openAIResp.Choices) > 0 {
		rawText = openAIResp.Choices[0].Message.Content
	} else {
		for _, c := range openAIResp.Content {
			if c.Type == "text" {
				rawText += c.Text
			}
		}
	}
	rawText = strings.TrimSpace(rawText)
	if strings.HasPrefix(rawText, "```") {
		if nl := strings.IndexByte(rawText, '\n'); nl != -1 {
			rawText = strings.TrimSuffix(rawText[nl+1:], "```")
			rawText = strings.TrimSpace(rawText)
		}
	}
	var analysis PassageAnalysis
	if err := json.Unmarshal([]byte(rawText), &analysis); err != nil || (analysis.Translation == "" && analysis.Summary == "") {
		return nil, usage, errors.New("AI 返回的短文解析格式无法读取")
	}
	if analysis.KeyPhrases == nil {
		analysis.KeyPhrases = []PassagePhraseItem{}
	}
	if analysis.GrammarPoints == nil {
		analysis.GrammarPoints = []PassageGrammarItem{}
	}
	return &analysis, usage, nil
}

func (s *Server) findPassageByID(userID, passageID string) (PassageDTO, error) {
	row := s.db.QueryRow(`
		SELECT id, title, content, source, note, analysis_json, created_at, updated_at
		FROM passages WHERE id = ? AND user_id = ?
	`, passageID, userID)
	return scanPassage(row)
}

func scanPassage(sc scanner) (PassageDTO, error) {
	var p PassageDTO
	var analysisJSON sql.NullString
	if err := sc.Scan(
		&p.ID, &p.Title, &p.Content, &p.Source, &p.Note, &analysisJSON, &p.CreatedAt, &p.UpdatedAt,
	); err != nil {
		return p, err
	}
	if analysisJSON.Valid && analysisJSON.String != "" {
		var a PassageAnalysis
		if json.Unmarshal([]byte(analysisJSON.String), &a) == nil {
			if a.KeyPhrases == nil {
				a.KeyPhrases = []PassagePhraseItem{}
			}
			if a.GrammarPoints == nil {
				a.GrammarPoints = []PassageGrammarItem{}
			}
			p.Analysis = &a
		}
	}
	return p, nil
}
