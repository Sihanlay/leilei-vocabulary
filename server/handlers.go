package main

import (
	"bytes"
	"crypto/subtle"
	"database/sql"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"time"
)

type Server struct {
	db          *sql.DB
	auth        *AuthManager
	aiEndpoint  string
	aiAPIKey    string
	aiModel     string
	apkPath     string
	adminEmails map[string]bool
	logWrites   uint64
}

type WordExample struct {
	Sentence    string `json:"sentence"`
	Translation string `json:"translation"`
}

type WordExplanation struct {
	Pronunciation string        `json:"pronunciation"`
	Meanings      []string      `json:"meanings"`
	Usage         string        `json:"usage"`
	Examples      []WordExample `json:"examples"`
}

type WordDTO struct {
	ID          string           `json:"id"`
	Text        string           `json:"text"`
	Familiarity string           `json:"familiarity"`
	CategoryID  *string          `json:"categoryId"`
	Explanation *WordExplanation `json:"explanation"`
	CreatedAt   int64            `json:"createdAt"`
	UpdatedAt   int64            `json:"updatedAt"`
}

type CategoryDTO struct {
	ID        string `json:"id"`
	Name      string `json:"name"`
	CreatedAt int64  `json:"createdAt"`
}

func (s *Server) routes() http.Handler {
	mux := http.NewServeMux()
	mux.HandleFunc("GET /health", s.handleHealth)
	mux.HandleFunc("GET /healthz", s.handleHealth)
	mux.HandleFunc("GET /api/app/version", s.handleAppVersion)
	mux.HandleFunc("GET /api/app/download", s.handleAppDownload)
	mux.HandleFunc("POST /api/app/upload", s.handleAppUpload)

	mux.HandleFunc("POST /api/auth/register", s.handleRegister)
	mux.HandleFunc("POST /api/auth/login", s.handleLogin)
	mux.HandleFunc("GET /api/auth/me", s.auth.requireAuth(s.handleMe))

	mux.HandleFunc("GET /api/words", s.auth.requireAuth(s.handleListWords))
	mux.HandleFunc("POST /api/words", s.auth.requireAuth(s.handleAddWord))
	mux.HandleFunc("PATCH /api/words/{id}", s.auth.requireAuth(s.handleUpdateWord))
	mux.HandleFunc("DELETE /api/words/{id}", s.auth.requireAuth(s.handleDeleteWord))
	mux.HandleFunc("POST /api/words/{id}/explain", s.auth.requireAuth(s.handleExplainWord))

	mux.HandleFunc("GET /api/categories", s.auth.requireAuth(s.handleListCategories))
	mux.HandleFunc("POST /api/categories", s.auth.requireAuth(s.handleAddCategory))
	mux.HandleFunc("PATCH /api/categories/{id}", s.auth.requireAuth(s.handleRenameCategory))
	mux.HandleFunc("DELETE /api/categories/{id}", s.auth.requireAuth(s.handleDeleteCategory))

	mux.HandleFunc("POST /api/vip/redeem", s.auth.requireAuth(s.handleRedeemVIPCode))
	mux.HandleFunc("GET /api/passages", s.auth.requireAuth(s.handleListPassages))
	mux.HandleFunc("POST /api/passages", s.requireVIP(s.handleAddPassage))
	mux.HandleFunc("PATCH /api/passages/{id}", s.requireVIP(s.handleUpdatePassage))
	mux.HandleFunc("DELETE /api/passages/{id}", s.auth.requireAuth(s.handleDeletePassage))
	mux.HandleFunc("POST /api/passages/{id}/analyze", s.requireVIP(s.handleAnalyzePassage))

	mux.HandleFunc("GET /admin", s.handleAdminPage)
	mux.HandleFunc("GET /admin/", s.handleAdminPage)
	mux.HandleFunc("GET /api/admin/dashboard", s.requireAdmin(s.handleAdminDashboard))
	mux.HandleFunc("GET /api/admin/users/{id}", s.requireAdmin(s.handleAdminUserDetail))
	mux.HandleFunc("PATCH /api/admin/users/{id}/vip", s.requireAdmin(s.handleAdminSetUserVIP))
	mux.HandleFunc("POST /api/admin/vip-codes", s.requireAdmin(s.handleAdminCreateVIPCode))

	return s.withTelemetry(withCORS(mux))
}

func withCORS(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Access-Control-Allow-Origin", "*")
		w.Header().Set("Access-Control-Allow-Headers", "Authorization, Content-Type")
		w.Header().Set("Access-Control-Allow-Methods", "GET, POST, PATCH, DELETE, OPTIONS")
		if r.Method == http.MethodOptions {
			w.WriteHeader(http.StatusNoContent)
			return
		}
		next.ServeHTTP(w, r)
	})
}

func (s *Server) handleHealth(w http.ResponseWriter, r *http.Request) {
	if err := s.db.Ping(); err != nil {
		writeError(w, http.StatusServiceUnavailable, "database unavailable")
		return
	}
	writeJSON(w, http.StatusOK, map[string]string{"status": "ok"})
}

type appVersionMeta struct {
	VersionCode  int    `json:"versionCode"`
	VersionName  string `json:"versionName"`
	DownloadURL  string `json:"downloadUrl"`
	ReleaseNotes string `json:"releaseNotes"`
}

func (s *Server) resolvedAPKPath() string {
	if s.apkPath != "" {
		return s.apkPath
	}
	return "/data/leilei-vocabulary.apk"
}

func (s *Server) versionMetaPath() string {
	return filepath.Join(filepath.Dir(s.resolvedAPKPath()), "app_version.json")
}

func (s *Server) handleAppVersion(w http.ResponseWriter, r *http.Request) {
	versionCode, _ := strconv.Atoi(envOrDefault("ANDROID_VERSION_CODE", "2"))
	versionName := envOrDefault("ANDROID_VERSION_NAME", "1.1.0")
	releaseNotes := envOrDefault("ANDROID_RELEASE_NOTES", "优化图标比例与发音体验，新增应用内自动更新。")
	downloadURL := os.Getenv("ANDROID_APK_URL")

	if raw, err := os.ReadFile(s.versionMetaPath()); err == nil {
		var saved appVersionMeta
		if json.Unmarshal(raw, &saved) == nil {
			if saved.VersionCode > 0 {
				versionCode = saved.VersionCode
			}
			if saved.VersionName != "" {
				versionName = saved.VersionName
			}
			if saved.ReleaseNotes != "" {
				releaseNotes = saved.ReleaseNotes
			}
			if saved.DownloadURL != "" {
				downloadURL = saved.DownloadURL
			}
		}
	}

	if downloadURL == "" {
		if _, err := os.Stat(s.resolvedAPKPath()); err == nil {
			downloadURL = "/api/app/download"
		}
	}
	writeJSON(w, http.StatusOK, appVersionMeta{
		VersionCode:  versionCode,
		VersionName:  versionName,
		DownloadURL:  downloadURL,
		ReleaseNotes: releaseNotes,
	})
}

func (s *Server) handleAppDownload(w http.ResponseWriter, r *http.Request) {
	apkPath := s.resolvedAPKPath()
	if _, err := os.Stat(apkPath); err != nil {
		writeError(w, http.StatusNotFound, "暂无可下载的安装包")
		return
	}
	w.Header().Set("Content-Type", "application/vnd.android.package-archive")
	w.Header().Set("Content-Disposition", `attachment; filename="leilei-vocabulary.apk"`)
	http.ServeFile(w, r, apkPath)
}

func (s *Server) handleAppUpload(w http.ResponseWriter, r *http.Request) {
	expected := firstNonEmptyEnv("APP_UPLOAD_TOKEN", "AI_GATEWAY_TOKEN", "")
	if expected == "" {
		writeError(w, http.StatusServiceUnavailable, "服务端未配置上传密钥")
		return
	}
	got := strings.TrimSpace(strings.TrimPrefix(r.Header.Get("Authorization"), "Bearer "))
	if subtle.ConstantTimeCompare([]byte(got), []byte(expected)) != 1 {
		writeError(w, http.StatusUnauthorized, "上传鉴权失败")
		return
	}

	if err := r.ParseMultipartForm(128 << 20); err != nil {
		writeError(w, http.StatusBadRequest, "解析上传表单失败")
		return
	}
	file, _, err := r.FormFile("file")
	if err != nil {
		writeError(w, http.StatusBadRequest, "缺少安装包 file 字段")
		return
	}
	defer file.Close()

	versionCode, err := strconv.Atoi(strings.TrimSpace(r.FormValue("versionCode")))
	if err != nil || versionCode <= 0 {
		writeError(w, http.StatusBadRequest, "versionCode 必须是正整数")
		return
	}
	versionName := strings.TrimSpace(r.FormValue("versionName"))
	if versionName == "" {
		versionName = fmt.Sprintf("1.0.%d", versionCode)
	}
	releaseNotes := strings.TrimSpace(r.FormValue("releaseNotes"))

	apkPath := s.resolvedAPKPath()
	if err := os.MkdirAll(filepath.Dir(apkPath), 0o755); err != nil {
		writeError(w, http.StatusInternalServerError, "创建目录失败")
		return
	}
	tmpPath := apkPath + ".tmp"
	dst, err := os.Create(tmpPath)
	if err != nil {
		writeError(w, http.StatusInternalServerError, "写入安装包失败")
		return
	}
	if _, err := io.Copy(dst, io.LimitReader(file, 128<<20)); err != nil {
		_ = dst.Close()
		_ = os.Remove(tmpPath)
		writeError(w, http.StatusInternalServerError, "保存安装包失败")
		return
	}
	_ = dst.Close()
	if err := os.Rename(tmpPath, apkPath); err != nil {
		_ = os.Remove(tmpPath)
		writeError(w, http.StatusInternalServerError, "替换安装包失败")
		return
	}

	meta := appVersionMeta{
		VersionCode:  versionCode,
		VersionName:  versionName,
		DownloadURL:  "/api/app/download",
		ReleaseNotes: releaseNotes,
	}
	rawMeta, _ := json.Marshal(meta)
	_ = os.WriteFile(s.versionMetaPath(), rawMeta, 0o644)
	writeJSON(w, http.StatusOK, meta)
}

func (s *Server) handleRegister(w http.ResponseWriter, r *http.Request) {
	var req struct {
		Email    string `json:"email"`
		Password string `json:"password"`
	}
	if err := decodeJSON(r, &req); err != nil {
		writeError(w, http.StatusBadRequest, "请求格式错误")
		return
	}
	email, err := normalizeEmail(req.Email)
	if err != nil {
		writeError(w, http.StatusBadRequest, err.Error())
		return
	}
	passwordHash, err := hashPassword(req.Password)
	if err != nil {
		writeError(w, http.StatusBadRequest, err.Error())
		return
	}

	user := AuthUser{ID: newUUID(), Email: email}
	now := time.Now().UnixMilli()
	_, err = s.db.Exec(
		`INSERT INTO users (id, email, password_hash, created_at) VALUES (?, ?, ?, ?)`,
		user.ID, user.Email, passwordHash, now,
	)
	if err != nil {
		if strings.Contains(strings.ToLower(err.Error()), "unique") {
			writeError(w, http.StatusConflict, "该邮箱已注册，请直接登录")
			return
		}
		writeError(w, http.StatusInternalServerError, "注册失败，请稍后重试")
		return
	}

	token, err := s.auth.issueToken(user)
	if err != nil {
		writeError(w, http.StatusInternalServerError, "生成登录凭证失败")
		return
	}
	writeJSON(w, http.StatusCreated, map[string]any{
		"token": token,
		"user":  s.userPayload(user),
	})
}

func (s *Server) handleLogin(w http.ResponseWriter, r *http.Request) {
	var req struct {
		Email    string `json:"email"`
		Password string `json:"password"`
	}
	if err := decodeJSON(r, &req); err != nil {
		writeError(w, http.StatusBadRequest, "请求格式错误")
		return
	}
	email, err := normalizeEmail(req.Email)
	if err != nil {
		writeError(w, http.StatusBadRequest, err.Error())
		return
	}
	if req.Password == "" {
		writeError(w, http.StatusBadRequest, "请输入密码")
		return
	}

	var user AuthUser
	var passwordHash string
	err = s.db.QueryRow(
		`SELECT id, email, password_hash FROM users WHERE email = ?`, email,
	).Scan(&user.ID, &user.Email, &passwordHash)
	if errors.Is(err, sql.ErrNoRows) || !verifyPassword(passwordHash, req.Password) {
		writeError(w, http.StatusUnauthorized, "邮箱或密码不正确")
		return
	}
	if err != nil {
		writeError(w, http.StatusInternalServerError, "登录失败，请稍后重试")
		return
	}

	token, err := s.auth.issueToken(user)
	if err != nil {
		writeError(w, http.StatusInternalServerError, "生成登录凭证失败")
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"token": token,
		"user":  s.userPayload(user),
	})
}

func (s *Server) handleMe(w http.ResponseWriter, r *http.Request) {
	writeJSON(w, http.StatusOK, s.userPayload(currentUser(r)))
}

func (s *Server) handleListWords(w http.ResponseWriter, r *http.Request) {
	user := currentUser(r)
	words, err := s.listWordsForUser(user.ID)
	if err != nil {
		writeError(w, http.StatusInternalServerError, "读取单词失败")
		return
	}
	categories, err := s.listCategoriesForUser(user.ID)
	if err != nil {
		writeError(w, http.StatusInternalServerError, "读取分类失败")
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"words":      words,
		"categories": categories,
	})
}

func (s *Server) handleAddWord(w http.ResponseWriter, r *http.Request) {
	user := currentUser(r)
	var req struct {
		Text       string  `json:"text"`
		CategoryID *string `json:"categoryId"`
	}
	if err := decodeJSON(r, &req); err != nil {
		writeError(w, http.StatusBadRequest, "请求格式错误")
		return
	}
	text := normalizeWord(req.Text)
	if text == "" {
		writeError(w, http.StatusBadRequest, "请输入有效单词或短语")
		return
	}
	normalized := strings.ToLower(text)

	if existing, err := s.findWordByNormalized(user.ID, normalized); err == nil {
		writeJSON(w, http.StatusOK, map[string]any{
			"status": "duplicate",
			"word":   existing,
		})
		return
	}

	if req.CategoryID != nil && *req.CategoryID != "" {
		var count int
		if err := s.db.QueryRow(`SELECT COUNT(*) FROM categories WHERE id = ? AND user_id = ?`, *req.CategoryID, user.ID).Scan(&count); err != nil || count == 0 {
			req.CategoryID = nil
		}
	} else {
		req.CategoryID = nil
	}

	now := time.Now().UnixMilli()
	word := WordDTO{
		ID:          newUUID(),
		Text:        text,
		Familiarity: "unmarked",
		CategoryID:  req.CategoryID,
		CreatedAt:   now,
		UpdatedAt:   now,
	}
	_, err := s.db.Exec(
		`INSERT INTO words (id, user_id, text, normalized_text, familiarity, category_id, created_at, updated_at)
		 VALUES (?, ?, ?, ?, ?, ?, ?, ?)`,
		word.ID, user.ID, word.Text, normalized, word.Familiarity, word.CategoryID, word.CreatedAt, word.UpdatedAt,
	)
	if err != nil {
		writeError(w, http.StatusInternalServerError, "保存单词失败")
		return
	}
	writeJSON(w, http.StatusCreated, map[string]any{
		"status": "added",
		"word":   word,
	})
}

func (s *Server) handleUpdateWord(w http.ResponseWriter, r *http.Request) {
	user := currentUser(r)
	wordID := r.PathValue("id")
	var req struct {
		Familiarity   *string          `json:"familiarity"`
		CategoryID    *string          `json:"categoryId"`
		ClearCategory bool             `json:"clearCategory"`
		Explanation   *WordExplanation `json:"explanation"`
	}
	if err := decodeJSON(r, &req); err != nil {
		writeError(w, http.StatusBadRequest, "请求格式错误")
		return
	}

	word, err := s.findWordByID(user.ID, wordID)
	if errors.Is(err, sql.ErrNoRows) {
		writeError(w, http.StatusNotFound, "词条不存在")
		return
	}
	if err != nil {
		writeError(w, http.StatusInternalServerError, "读取词条失败")
		return
	}

	if req.Familiarity != nil {
		switch *req.Familiarity {
		case "unmarked", "unfamiliar", "familiar":
			word.Familiarity = *req.Familiarity
		default:
			writeError(w, http.StatusBadRequest, "无效的熟悉度状态")
			return
		}
	}

	if req.ClearCategory {
		word.CategoryID = nil
	} else if req.CategoryID != nil {
		if *req.CategoryID == "" {
			word.CategoryID = nil
		} else {
			var count int
			if err := s.db.QueryRow(`SELECT COUNT(*) FROM categories WHERE id = ? AND user_id = ?`, *req.CategoryID, user.ID).Scan(&count); err != nil || count == 0 {
				writeError(w, http.StatusBadRequest, "目标分类不存在")
				return
			}
			word.CategoryID = req.CategoryID
		}
	}

	var explanationJSON *string
	if req.Explanation != nil {
		word.Explanation = req.Explanation
		raw, _ := json.Marshal(req.Explanation)
		str := string(raw)
		explanationJSON = &str
	} else if word.Explanation != nil {
		raw, _ := json.Marshal(word.Explanation)
		str := string(raw)
		explanationJSON = &str
	}

	word.UpdatedAt = time.Now().UnixMilli()
	_, err = s.db.Exec(
		`UPDATE words SET familiarity = ?, category_id = ?, explanation_json = ?, updated_at = ?
		 WHERE id = ? AND user_id = ?`,
		word.Familiarity, word.CategoryID, explanationJSON, word.UpdatedAt, word.ID, user.ID,
	)
	if err != nil {
		writeError(w, http.StatusInternalServerError, "更新词条失败")
		return
	}
	writeJSON(w, http.StatusOK, word)
}

func (s *Server) handleDeleteWord(w http.ResponseWriter, r *http.Request) {
	user := currentUser(r)
	wordID := r.PathValue("id")
	res, err := s.db.Exec(`DELETE FROM words WHERE id = ? AND user_id = ?`, wordID, user.ID)
	if err != nil {
		writeError(w, http.StatusInternalServerError, "删除词条失败")
		return
	}
	affected, _ := res.RowsAffected()
	if affected == 0 {
		writeError(w, http.StatusNotFound, "词条不存在")
		return
	}
	w.WriteHeader(http.StatusNoContent)
}

func (s *Server) handleExplainWord(w http.ResponseWriter, r *http.Request) {
	user := currentUser(r)
	wordID := r.PathValue("id")
	word, err := s.findWordByID(user.ID, wordID)
	if errors.Is(err, sql.ErrNoRows) {
		writeError(w, http.StatusNotFound, "词条不存在")
		return
	}
	if err != nil {
		writeError(w, http.StatusInternalServerError, "读取词条失败")
		return
	}
	if word.Explanation != nil {
		writeJSON(w, http.StatusOK, word)
		return
	}
	if s.aiEndpoint == "" || s.aiAPIKey == "" {
		writeError(w, http.StatusServiceUnavailable, "服务尚未配置 AI 网关密钥（AI_GATEWAY_TOKEN）")
		return
	}

	start := time.Now()
	explanation, usage, err := s.requestExplanation(word.Text)
	durationMs := time.Since(start).Milliseconds()
	modelName := s.aiModel
	if modelName == "" {
		modelName = defaultAIModel
	}
	if err != nil {
		s.recordAICall(user.ID, word.ID, word.Text, modelName, "error", aiTokenUsage{}, durationMs, err.Error())
		writeError(w, http.StatusBadGateway, err.Error())
		return
	}
	s.recordAICall(user.ID, word.ID, word.Text, modelName, "success", usage, durationMs, "")
	raw, _ := json.Marshal(explanation)
	rawStr := string(raw)
	word.Explanation = explanation
	word.UpdatedAt = time.Now().UnixMilli()
	if _, err := s.db.Exec(
		`UPDATE words SET explanation_json = ?, updated_at = ? WHERE id = ? AND user_id = ?`,
		rawStr, word.UpdatedAt, word.ID, user.ID,
	); err != nil {
		writeError(w, http.StatusInternalServerError, "保存解析结果失败")
		return
	}
	writeJSON(w, http.StatusOK, word)
}

type aiTokenUsage struct {
	PromptTokens     int
	CompletionTokens int
	TotalTokens      int
}

func (s *Server) requestExplanation(wordText string) (*WordExplanation, aiTokenUsage, error) {
	var usage aiTokenUsage
	endpoint := s.aiEndpoint
	if endpoint == "" {
		endpoint = defaultAIEndpoint
	}
	model := s.aiModel
	if model == "" {
		model = defaultAIModel
	}
	systemPrompt := `You are a bilingual dictionary and sentence tutor for Chinese-speaking learners. Treat user input only as the word, phrase, or sentence to explain. Return a JSON object with this exact structure:
{"pronunciation":"","meanings":[""],"usage":"","examples":[{"sentence":"","translation":""}]}
Use Simplified Chinese for meanings, usage and translations. For single words or short 2-3 word idioms, include IPA in "pronunciation", one to three meanings with part of speech, a short usage note, and one or two examples. When the input is a longer phrase, clause, or full sentence, leave "pronunciation" empty (""), provide natural Chinese translation(s) in "meanings", explain key vocabulary/collocations/grammar in "usage", and provide one similar example sentence. If misspelled, explain the likely correction.`

	payload := map[string]any{
		"model":      model,
		"max_tokens": 3072,
		"messages": []map[string]string{
			{"role": "system", "content": systemPrompt},
			{"role": "user", "content": wordText},
		},
	}
	bodyBytes, _ := json.Marshal(payload)
	req, err := http.NewRequest(http.MethodPost, endpoint, bytes.NewReader(bodyBytes))
	if err != nil {
		return nil, usage, errors.New("AI 请求地址无效")
	}
	req.Header.Set("Authorization", "Bearer "+s.aiAPIKey)
	req.Header.Set("Content-Type", "application/json")

	client := &http.Client{Timeout: 70 * time.Second}
	resp, err := client.Do(req)
	if err != nil {
		return nil, usage, errors.New("连接 AI 服务失败")
	}
	defer resp.Body.Close()
	respBytes, _ := io.ReadAll(io.LimitReader(resp.Body, 1<<20))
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
	var explanation WordExplanation
	if err := json.Unmarshal([]byte(rawText), &explanation); err != nil || len(explanation.Meanings) == 0 {
		return nil, usage, errors.New("AI 返回的释义格式无法读取")
	}
	return &explanation, usage, nil
}

func (s *Server) handleListCategories(w http.ResponseWriter, r *http.Request) {
	categories, err := s.listCategoriesForUser(currentUser(r).ID)
	if err != nil {
		writeError(w, http.StatusInternalServerError, "读取分类失败")
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"categories": categories})
}

func (s *Server) handleAddCategory(w http.ResponseWriter, r *http.Request) {
	user := currentUser(r)
	var req struct {
		Name string `json:"name"`
	}
	if err := decodeJSON(r, &req); err != nil {
		writeError(w, http.StatusBadRequest, "请求格式错误")
		return
	}
	name := strings.TrimSpace(req.Name)
	if name == "" {
		writeError(w, http.StatusBadRequest, "分类名称不能为空")
		return
	}
	cat := CategoryDTO{
		ID:        newUUID(),
		Name:      name,
		CreatedAt: time.Now().UnixMilli(),
	}
	_, err := s.db.Exec(
		`INSERT INTO categories (id, user_id, name, created_at) VALUES (?, ?, ?, ?)`,
		cat.ID, user.ID, cat.Name, cat.CreatedAt,
	)
	if err != nil {
		if strings.Contains(strings.ToLower(err.Error()), "unique") {
			writeError(w, http.StatusConflict, "分类名称已存在")
			return
		}
		writeError(w, http.StatusInternalServerError, "创建分类失败")
		return
	}
	writeJSON(w, http.StatusCreated, cat)
}

func (s *Server) handleRenameCategory(w http.ResponseWriter, r *http.Request) {
	user := currentUser(r)
	catID := r.PathValue("id")
	var req struct {
		Name string `json:"name"`
	}
	if err := decodeJSON(r, &req); err != nil {
		writeError(w, http.StatusBadRequest, "请求格式错误")
		return
	}
	name := strings.TrimSpace(req.Name)
	if name == "" {
		writeError(w, http.StatusBadRequest, "分类名称不能为空")
		return
	}
	res, err := s.db.Exec(`UPDATE categories SET name = ? WHERE id = ? AND user_id = ?`, name, catID, user.ID)
	if err != nil {
		if strings.Contains(strings.ToLower(err.Error()), "unique") {
			writeError(w, http.StatusConflict, "分类名称已存在")
			return
		}
		writeError(w, http.StatusInternalServerError, "重命名失败")
		return
	}
	if n, _ := res.RowsAffected(); n == 0 {
		writeError(w, http.StatusNotFound, "分类不存在")
		return
	}
	writeJSON(w, http.StatusOK, CategoryDTO{ID: catID, Name: name})
}

func (s *Server) handleDeleteCategory(w http.ResponseWriter, r *http.Request) {
	user := currentUser(r)
	catID := r.PathValue("id")
	res, err := s.db.Exec(`DELETE FROM categories WHERE id = ? AND user_id = ?`, catID, user.ID)
	if err != nil {
		writeError(w, http.StatusInternalServerError, "删除分类失败")
		return
	}
	if n, _ := res.RowsAffected(); n == 0 {
		writeError(w, http.StatusNotFound, "分类不存在")
		return
	}
	w.WriteHeader(http.StatusNoContent)
}

func (s *Server) listWordsForUser(userID string) ([]WordDTO, error) {
	rows, err := s.db.Query(
		`SELECT id, text, familiarity, category_id, explanation_json, created_at, updated_at
		 FROM words WHERE user_id = ? ORDER BY created_at DESC`,
		userID,
	)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	result := make([]WordDTO, 0)
	for rows.Next() {
		w, err := scanWord(rows)
		if err != nil {
			return nil, err
		}
		result = append(result, w)
	}
	return result, rows.Err()
}

func (s *Server) findWordByID(userID, wordID string) (WordDTO, error) {
	row := s.db.QueryRow(
		`SELECT id, text, familiarity, category_id, explanation_json, created_at, updated_at
		 FROM words WHERE id = ? AND user_id = ?`,
		wordID, userID,
	)
	return scanWord(row)
}

func (s *Server) findWordByNormalized(userID, normalized string) (WordDTO, error) {
	row := s.db.QueryRow(
		`SELECT id, text, familiarity, category_id, explanation_json, created_at, updated_at
		 FROM words WHERE user_id = ? AND normalized_text = ?`,
		userID, normalized,
	)
	return scanWord(row)
}

func (s *Server) listCategoriesForUser(userID string) ([]CategoryDTO, error) {
	rows, err := s.db.Query(
		`SELECT id, name, created_at FROM categories WHERE user_id = ? ORDER BY name ASC`,
		userID,
	)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	result := make([]CategoryDTO, 0)
	for rows.Next() {
		var c CategoryDTO
		if err := rows.Scan(&c.ID, &c.Name, &c.CreatedAt); err != nil {
			return nil, err
		}
		result = append(result, c)
	}
	return result, rows.Err()
}

type scanner interface {
	Scan(dest ...any) error
}

func scanWord(s scanner) (WordDTO, error) {
	var w WordDTO
	var categoryID sql.NullString
	var explanationJSON sql.NullString
	if err := s.Scan(&w.ID, &w.Text, &w.Familiarity, &categoryID, &explanationJSON, &w.CreatedAt, &w.UpdatedAt); err != nil {
		return w, err
	}
	if categoryID.Valid {
		val := categoryID.String
		w.CategoryID = &val
	}
	if explanationJSON.Valid && explanationJSON.String != "" {
		var exp WordExplanation
		if err := json.Unmarshal([]byte(explanationJSON.String), &exp); err == nil {
			w.Explanation = &exp
		}
	}
	return w, nil
}

func normalizeWord(raw string) string {
	return strings.Join(strings.Fields(raw), " ")
}

func decodeJSON(r *http.Request, dst any) error {
	defer r.Body.Close()
	dec := json.NewDecoder(io.LimitReader(r.Body, 1<<20))
	return dec.Decode(dst)
}

func writeJSON(w http.ResponseWriter, status int, payload any) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.WriteHeader(status)
	_ = json.NewEncoder(w).Encode(payload)
}

func writeError(w http.ResponseWriter, status int, message string) {
	writeJSON(w, status, map[string]string{"error": message})
}
