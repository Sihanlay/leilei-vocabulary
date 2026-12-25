FROM golang:1.24-alpine AS builder

ENV GOTOOLCHAIN=auto
WORKDIR /app
COPY go.mod go.sum ./
RUN go mod download

COPY *.go *.html ./
RUN CGO_ENABLED=0 GOOS=linux go build -ldflags="-s -w" -o /leilei-server .

FROM alpine:3.21

RUN apk add --no-cache ca-certificates tzdata
WORKDIR /app
COPY --from=builder /leilei-server /app/leilei-server

RUN mkdir -p /data
ENV PORT=8080 \
    DATABASE_PATH=/data/wordbook.sqlite \
    AI_ENDPOINT=https://public-ai.ryuryu.fun:8081/v1/chat/completions \
    AI_MODEL=command-code/deepseek/deepseek-v4-flash

EXPOSE 8080
VOLUME ["/data"]

HEALTHCHECK --interval=30s --timeout=5s --start-period=5s --retries=3 \
  CMD wget -qO- http://127.0.0.1:${PORT}/healthz || exit 1

ENTRYPOINT ["/app/leilei-server"]
