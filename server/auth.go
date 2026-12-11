package main

import (
	"context"
	"crypto/hmac"
	"crypto/rand"
	"crypto/sha256"
	"encoding/base64"
	"encoding/hex"
	"encoding/json"
	"errors"
	"net/http"
	"net/mail"
	"os"
	"path/filepath"
	"strings"
	"time"

	"golang.org/x/crypto/bcrypt"
)

type contextKey string

const userContextKey contextKey = "auth_user"

type AuthUser struct {
	ID    string `json:"id"`
	Email string `json:"email"`
}

type tokenClaims struct {
	Sub   string `json:"sub"`
	Email string `json:"email"`
	Exp   int64  `json:"exp"`
}

type AuthManager struct {
	secret []byte
}

func newAuthManager(envSecret, dbPath string) (*AuthManager, error) {
	if s := strings.TrimSpace(envSecret); s != "" {
		return &AuthManager{secret: []byte(s)}, nil
	}
	if dbPath != ":memory:" {
		secretPath := filepath.Join(filepath.Dir(dbPath), ".jwt_secret")
		if b, err := os.ReadFile(secretPath); err == nil && len(strings.TrimSpace(string(b))) >= 32 {
			return &AuthManager{secret: []byte(strings.TrimSpace(string(b)))}, nil
		}
		buf := make([]byte, 32)
		if _, err := rand.Read(buf); err != nil {
			return nil, err
		}
		hexSecret := hex.EncodeToString(buf)
		if err := os.MkdirAll(filepath.Dir(secretPath), 0o755); err == nil {
			_ = os.WriteFile(secretPath, []byte(hexSecret), 0o600)
		}
		return &AuthManager{secret: []byte(hexSecret)}, nil
	}
	buf := make([]byte, 32)
	if _, err := rand.Read(buf); err != nil {
		return nil, err
	}
	return &AuthManager{secret: buf}, nil
}

func normalizeEmail(raw string) (string, error) {
	trimmed := strings.ToLower(strings.TrimSpace(raw))
	if trimmed == "" || len(trimmed) > 254 {
		return "", errors.New("请输入有效的邮箱地址")
	}
	addr, err := mail.ParseAddress(trimmed)
	if err != nil || addr.Address != trimmed || !strings.Contains(trimmed, ".") {
		return "", errors.New("邮箱格式不正确")
	}
	return trimmed, nil
}

func hashPassword(password string) (string, error) {
	if len(password) < 6 {
		return "", errors.New("密码长度至少为 6 位")
	}
	if len(password) > 72 {
		return "", errors.New("密码长度不能超过 72 位")
	}
	hash, err := bcrypt.GenerateFromPassword([]byte(password), bcrypt.DefaultCost)
	if err != nil {
		return "", err
	}
	return string(hash), nil
}

func verifyPassword(hash, password string) bool {
	return bcrypt.CompareHashAndPassword([]byte(hash), []byte(password)) == nil
}

func (a *AuthManager) issueToken(user AuthUser) (string, error) {
	header := base64.RawURLEncoding.EncodeToString([]byte(`{"alg":"HS256","typ":"JWT"}`))
	claimsBytes, err := json.Marshal(tokenClaims{
		Sub:   user.ID,
		Email: user.Email,
		Exp:   time.Now().Add(90 * 24 * time.Hour).Unix(),
	})
	if err != nil {
		return "", err
	}
	payload := base64.RawURLEncoding.EncodeToString(claimsBytes)
	signingInput := header + "." + payload
	mac := hmac.New(sha256.New, a.secret)
	mac.Write([]byte(signingInput))
	sig := base64.RawURLEncoding.EncodeToString(mac.Sum(nil))
	return signingInput + "." + sig, nil
}

func (a *AuthManager) parseToken(token string) (*AuthUser, error) {
	parts := strings.Split(token, ".")
	if len(parts) != 3 {
		return nil, errors.New("invalid token")
	}
	signingInput := parts[0] + "." + parts[1]
	mac := hmac.New(sha256.New, a.secret)
	mac.Write([]byte(signingInput))
	expectedSig := mac.Sum(nil)
	actualSig, err := base64.RawURLEncoding.DecodeString(parts[2])
	if err != nil || !hmac.Equal(expectedSig, actualSig) {
		return nil, errors.New("invalid signature")
	}
	payloadBytes, err := base64.RawURLEncoding.DecodeString(parts[1])
	if err != nil {
		return nil, errors.New("invalid payload")
	}
	var claims tokenClaims
	if err := json.Unmarshal(payloadBytes, &claims); err != nil {
		return nil, errors.New("invalid claims")
	}
	if claims.Sub == "" || time.Now().Unix() > claims.Exp {
		return nil, errors.New("token expired")
	}
	return &AuthUser{ID: claims.Sub, Email: claims.Email}, nil
}

func (a *AuthManager) requireAuth(next http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		authHeader := r.Header.Get("Authorization")
		if !strings.HasPrefix(authHeader, "Bearer ") {
			writeError(w, http.StatusUnauthorized, "请先登录")
			return
		}
		token := strings.TrimSpace(strings.TrimPrefix(authHeader, "Bearer "))
		user, err := a.parseToken(token)
		if err != nil {
			writeError(w, http.StatusUnauthorized, "登录已过期，请重新登录")
			return
		}
		ctx := context.WithValue(r.Context(), userContextKey, *user)
		next(w, r.WithContext(ctx))
	}
}

func currentUser(r *http.Request) AuthUser {
	u, _ := r.Context().Value(userContextKey).(AuthUser)
	return u
}

func newUUID() string {
	b := make([]byte, 16)
	_, _ = rand.Read(b)
	b[6] = (b[6] & 0x0f) | 0x40
	b[8] = (b[8] & 0x3f) | 0x80
	return hex.EncodeToString(b[0:4]) + "-" +
		hex.EncodeToString(b[4:6]) + "-" +
		hex.EncodeToString(b[6:8]) + "-" +
		hex.EncodeToString(b[8:10]) + "-" +
		hex.EncodeToString(b[10:16])
}
