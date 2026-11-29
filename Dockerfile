# syntax=docker/dockerfile:1

# ==============================================================================
# Stage 1: Build static Go 1.26.0 SDUI BFF binary
# ==============================================================================
FROM golang:1.26.0-alpine AS builder

WORKDIR /src/bff

# Download dependencies first for deterministic Docker layer caching.
COPY bff/go.mod bff/go.sum ./
RUN go mod download

COPY bff/ ./

ARG TARGETOS=linux
ARG TARGETARCH

RUN CGO_ENABLED=0 GOOS=${TARGETOS} GOARCH=${TARGETARCH} \
    go build -trimpath -ldflags="-s -w" -o /out/abeta-sdui-bff ./cmd/bff

# ==============================================================================
# Stage 2: Hardened non-root Alpine runtime with /healthz HEALTHCHECK
# ==============================================================================
FROM alpine:3.21 AS runtime

LABEL org.opencontainers.image.title="Abeta SDUI BFF" \
      org.opencontainers.image.description="Clean Architecture Go 1.26.0 SDUI Backend-For-Frontend for Abeta KMP Kit" \
      org.opencontainers.image.source="https://github.com/Abeta-dev/kmp" \
      org.opencontainers.image.url="https://github.com/Abeta-dev/kmp" \
      org.opencontainers.image.documentation="https://github.com/Abeta-dev/kmp/blob/main/README.md" \
      org.opencontainers.image.vendor="abeta-dev" \
      org.opencontainers.image.licenses="Apache-2.0"

RUN apk add --no-cache ca-certificates tzdata \
    && addgroup -g 10001 -S abeta \
    && adduser -u 10001 -S -G abeta -H -D abeta

WORKDIR /app

COPY --from=builder --chown=10001:10001 /out/abeta-sdui-bff /usr/local/bin/abeta-sdui-bff

ENV PORT=8080 \
    GIN_MODE=release \
    SERVICE_NAME=abeta-sdui-bff

EXPOSE 8080

USER 10001:10001

HEALTHCHECK --interval=30s --timeout=3s --start-period=5s --retries=3 \
    CMD ["sh", "-c", "wget -q -T 2 --spider http://127.0.0.1:${PORT:-8080}/healthz || exit 1"]

ENTRYPOINT ["/usr/local/bin/abeta-sdui-bff"]
