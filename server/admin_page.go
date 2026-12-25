package main

import (
	_ "embed"
	"net/http"
)

//go:embed admin_page.html
var adminDashboardHTML []byte

func (s *Server) handleAdminPage(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	w.Header().Set("Cache-Control", "no-store")
	w.WriteHeader(http.StatusOK)
	_, _ = w.Write(adminDashboardHTML)
}
