package main

import (
	"context"
	"log"
	"net/http"
	"os"
	"os/signal"
	"syscall"
	"time"
)

const (
	defaultDatabasePath = "./data/wordbook.sqlite"
	defaultAIEndpoint   = "https://public-ai.ryuryu.fun:8081/v1/chat/completions"
	defaultAIModel      = "command-code/deepseek/deepseek-v4-flash"
)

func main() {
	port := envOrDefault("PORT", "8080")
	dbPath := firstNonEmptyEnv("DATABASE_PATH", "DB_PATH", defaultDatabasePath)

	db, err := openDB(dbPath)
	if err != nil {
		log.Fatalf("init database: %v", err)
	}
	defer db.Close()

	auth, err := newAuthManager(os.Getenv("JWT_SECRET"), dbPath)
	if err != nil {
		log.Fatalf("init auth: %v", err)
	}

	srv := &Server{
		db:          db,
		auth:        auth,
		aiEndpoint:  firstNonEmptyEnv("AI_ENDPOINT", "", defaultAIEndpoint),
		aiAPIKey:    firstNonEmptyEnv("AI_GATEWAY_TOKEN", "AI_API_KEY", ""),
		aiModel:     firstNonEmptyEnv("AI_MODEL", "", defaultAIModel),
		apkPath:     envOrDefault("ANDROID_APK_PATH", "/data/leilei-vocabulary.apk"),
		adminEmails: parseAdminEmails(os.Getenv("ADMIN_EMAILS")),
	}

	httpServer := &http.Server{
		Addr:              ":" + port,
		Handler:           srv.routes(),
		ReadHeaderTimeout: 10 * time.Second,
	}

	go func() {
		log.Printf("leilei-vocabulary server listening on :%s (db: %s, ai_model: %s)", port, dbPath, srv.aiModel)
		if err := httpServer.ListenAndServe(); err != nil && err != http.ErrServerClosed {
			log.Fatalf("server error: %v", err)
		}
	}()

	stop := make(chan os.Signal, 1)
	signal.Notify(stop, syscall.SIGINT, syscall.SIGTERM)
	<-stop

	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	_ = httpServer.Shutdown(ctx)
}

func envOrDefault(key, fallback string) string {
	if v := os.Getenv(key); v != "" {
		return v
	}
	return fallback
}

func firstNonEmptyEnv(primary, secondary, fallback string) string {
	if primary != "" {
		if v := os.Getenv(primary); v != "" {
			return v
		}
	}
	if secondary != "" {
		if v := os.Getenv(secondary); v != "" {
			return v
		}
	}
	return fallback
}
