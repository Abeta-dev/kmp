package server_test

import (
	"net/http"
	"net/http/httptest"
	"testing"
	"time"

	"github.com/abeta-dev/go-libs/ginmw"
	"github.com/abeta-dev/kmp/bff/pkg/sdui/server"
	"github.com/gin-gonic/gin"
	"github.com/golang-jwt/jwt/v5"
	"github.com/google/uuid"
)

func signClaims(t *testing.T, secret []byte, claims *ginmw.Claims) string {
	t.Helper()
	tok, err := jwt.NewWithClaims(jwt.SigningMethodHS256, claims).SignedString(secret)
	if err != nil {
		t.Fatalf("sign: %v", err)
	}
	return tok
}

func authStatus(r *gin.Engine, token string) int {
	w := httptest.NewRecorder()
	req := httptest.NewRequest(http.MethodGet, "/me", nil)
	req.Header.Set("Authorization", "Bearer "+token)
	r.ServeHTTP(w, req)
	return w.Code
}

func newAuthRouter(mw gin.HandlerFunc) *gin.Engine {
	gin.SetMode(gin.TestMode)
	r := gin.New()
	r.Use(mw)
	r.GET("/me", func(c *gin.Context) { c.String(http.StatusOK, "ok") })
	return r
}

func TestJWTAuthMiddleware_RequiresExpiration(t *testing.T) {
	secret := []byte("exp-required-secret-key-minimum-32-bytes")
	r := newAuthRouter(server.JWTAuthMiddleware(secret))

	noExp := signClaims(t, secret, &ginmw.Claims{UserID: uuid.New()})
	if code := authStatus(r, noExp); code != http.StatusUnauthorized {
		t.Fatalf("token without exp: expected 401, got %d", code)
	}

	expired := signClaims(t, secret, &ginmw.Claims{
		UserID:           uuid.New(),
		RegisteredClaims: jwt.RegisteredClaims{ExpiresAt: jwt.NewNumericDate(time.Now().Add(-time.Minute))},
	})
	if code := authStatus(r, expired); code != http.StatusUnauthorized {
		t.Fatalf("expired token: expected 401, got %d", code)
	}

	valid, err := server.GenerateHS256Token(secret, &ginmw.Claims{UserID: uuid.New()}, time.Minute)
	if err != nil {
		t.Fatalf("GenerateHS256Token: %v", err)
	}
	if code := authStatus(r, valid); code != http.StatusOK {
		t.Fatalf("valid token: expected 200, got %d", code)
	}
}

func TestJWTAuthMiddlewareWithOptions_VerifiesIssuerAndAudience(t *testing.T) {
	secret := []byte("iss-aud-secret-key-minimum-32-bytes!!!!")
	r := newAuthRouter(server.JWTAuthMiddlewareWithOptions(secret, server.JWTOptions{
		Issuer:   "https://auth.abeta.dev",
		Audience: "abeta-sdui-bff",
	}))
	exp := jwt.NewNumericDate(time.Now().Add(time.Minute))

	cases := []struct {
		name string
		reg  jwt.RegisteredClaims
		want int
	}{
		{"matching iss and aud", jwt.RegisteredClaims{Issuer: "https://auth.abeta.dev", Audience: jwt.ClaimStrings{"abeta-sdui-bff"}, ExpiresAt: exp}, http.StatusOK},
		{"wrong issuer", jwt.RegisteredClaims{Issuer: "https://evil.example", Audience: jwt.ClaimStrings{"abeta-sdui-bff"}, ExpiresAt: exp}, http.StatusUnauthorized},
		{"wrong audience", jwt.RegisteredClaims{Issuer: "https://auth.abeta.dev", Audience: jwt.ClaimStrings{"other-service"}, ExpiresAt: exp}, http.StatusUnauthorized},
		{"missing audience", jwt.RegisteredClaims{Issuer: "https://auth.abeta.dev", ExpiresAt: exp}, http.StatusUnauthorized},
		{"missing exp", jwt.RegisteredClaims{Issuer: "https://auth.abeta.dev", Audience: jwt.ClaimStrings{"abeta-sdui-bff"}}, http.StatusUnauthorized},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			tok := signClaims(t, secret, &ginmw.Claims{UserID: uuid.New(), RegisteredClaims: tc.reg})
			if code := authStatus(r, tok); code != tc.want {
				t.Fatalf("expected %d, got %d", tc.want, code)
			}
		})
	}
}

func TestJWTAuthMiddlewareWithOptions_LeewayToleratesSmallSkew(t *testing.T) {
	secret := []byte("leeway-secret-key-minimum-32-bytes!!!!!")
	r := newAuthRouter(server.JWTAuthMiddlewareWithOptions(secret, server.JWTOptions{Leeway: time.Minute}))
	justExpired := signClaims(t, secret, &ginmw.Claims{
		UserID:           uuid.New(),
		RegisteredClaims: jwt.RegisteredClaims{ExpiresAt: jwt.NewNumericDate(time.Now().Add(-10 * time.Second))},
	})
	if code := authStatus(r, justExpired); code != http.StatusOK {
		t.Fatalf("expected leeway to accept 10s-expired token, got %d", code)
	}
}

func TestJWTAuthMiddleware_RejectsShortSecrets(t *testing.T) {
	shortSecrets := [][]byte{
		nil,
		[]byte(""),
		[]byte("                                "), // 32 spaces -> 0 trimmed bytes
		[]byte("short-secret"),
		[]byte("thirty-one-byte-secret-key-1234"), // 31 bytes
		[]byte("  thirty-one-byte-secret-key-1234  "),
	}
	claims := &ginmw.Claims{
		UserID:           uuid.New(),
		RegisteredClaims: jwt.RegisteredClaims{ExpiresAt: jwt.NewNumericDate(time.Now().Add(time.Minute))},
	}

	for _, secret := range shortSecrets {
		if _, err := server.GenerateHS256Token(secret, claims, time.Minute); err == nil {
			t.Fatalf("GenerateHS256Token accepted short secret (%d bytes)", len(secret))
		}
		tok := signClaims(t, secret, claims)
		r := newAuthRouter(server.JWTAuthMiddleware(secret))
		if code := authStatus(r, tok); code != http.StatusUnauthorized {
			t.Fatalf("short secret (%d bytes): expected fail-closed 401, got %d", len(secret), code)
		}
	}

	exact32 := []byte("0123456789abcdef0123456789abcdef")
	tok, err := server.GenerateHS256Token(exact32, &ginmw.Claims{UserID: uuid.New()}, time.Minute)
	if err != nil {
		t.Fatalf("32-byte secret should succeed: %v", err)
	}
	r := newAuthRouter(server.JWTAuthMiddleware(exact32))
	if code := authStatus(r, tok); code != http.StatusOK {
		t.Fatalf("32-byte secret: expected 200, got %d", code)
	}
}

func TestJWTAuthMiddlewareWithOptions_ValidatesIssuedAt(t *testing.T) {
	secret := []byte("iat-validation-secret-key-minimum-32b!")
	now := time.Now()

	futureToken := signClaims(t, secret, &ginmw.Claims{
		UserID: uuid.New(),
		RegisteredClaims: jwt.RegisteredClaims{
			IssuedAt:  jwt.NewNumericDate(now.Add(2 * time.Minute)),
			ExpiresAt: jwt.NewNumericDate(now.Add(10 * time.Minute)),
		},
	})
	strictRouter := newAuthRouter(server.JWTAuthMiddleware(secret))
	if code := authStatus(strictRouter, futureToken); code != http.StatusUnauthorized {
		t.Fatalf("future iat without leeway: expected 401, got %d", code)
	}

	leewayRouter := newAuthRouter(server.JWTAuthMiddlewareWithOptions(secret, server.JWTOptions{Leeway: time.Minute}))
	if code := authStatus(leewayRouter, futureToken); code != http.StatusUnauthorized {
		t.Fatalf("future iat beyond 1m leeway: expected 401, got %d", code)
	}

	slightlyAheadToken := signClaims(t, secret, &ginmw.Claims{
		UserID: uuid.New(),
		RegisteredClaims: jwt.RegisteredClaims{
			IssuedAt:  jwt.NewNumericDate(now.Add(10 * time.Second)),
			ExpiresAt: jwt.NewNumericDate(now.Add(10 * time.Minute)),
		},
	})
	if code := authStatus(leewayRouter, slightlyAheadToken); code != http.StatusOK {
		t.Fatalf("future iat within 1m leeway: expected 200, got %d", code)
	}
}
