package server

import (
	"bytes"
	"errors"
	"net/http"
	"strings"
	"time"

	"github.com/abeta-dev/go-libs/ginmw"
	"github.com/gin-gonic/gin"
	"github.com/golang-jwt/jwt/v5"
)

// minJWTSecretLength enforces RFC 7518 Section 3.2 (>= 256 bits) for HS256 keys.
const minJWTSecretLength = 32

// JWTOptions configures registered-claim validation for JWTAuthMiddlewareWithOptions.
//
// Expiration (`exp`) is always required, and `iat` (when present) is validated against the
// current time. Issuer and Audience are verified when non-empty; Leeway tolerates small clock
// skew for `exp`, `nbf`, and `iat`.
type JWTOptions struct {
	Issuer   string
	Audience string
	Leeway   time.Duration
}

// JWTAuthMiddleware returns a per-router HS256 JWT authentication middleware that
// closes over an immutable defensive copy of secret (never mutating global ginmw state).
// Fails closed with a standard ginmw.Envelope 401 when secret is shorter than 32 bytes
// (after trimming whitespace) or token is invalid. Tokens without an `exp` claim are
// rejected. Use JWTAuthMiddlewareWithOptions to also verify `iss` and `aud`.
func JWTAuthMiddleware(secret []byte) gin.HandlerFunc {
	return JWTAuthMiddlewareWithOptions(secret, JWTOptions{})
}

// JWTAuthMiddlewareWithOptions is JWTAuthMiddleware with issuer, audience, and leeway checks.
func JWTAuthMiddlewareWithOptions(secret []byte, opts JWTOptions) gin.HandlerFunc {
	var key []byte
	if len(bytes.TrimSpace(secret)) >= minJWTSecretLength {
		key = bytes.Clone(secret)
	}
	parserOpts := []jwt.ParserOption{
		jwt.WithValidMethods([]string{jwt.SigningMethodHS256.Alg()}),
		jwt.WithExpirationRequired(),
		jwt.WithIssuedAt(),
	}
	if issuer := strings.TrimSpace(opts.Issuer); issuer != "" {
		parserOpts = append(parserOpts, jwt.WithIssuer(issuer))
	}
	if audience := strings.TrimSpace(opts.Audience); audience != "" {
		parserOpts = append(parserOpts, jwt.WithAudience(audience))
	}
	if opts.Leeway > 0 {
		parserOpts = append(parserOpts, jwt.WithLeeway(opts.Leeway))
	}

	return func(c *gin.Context) {
		if len(key) == 0 {
			ginmw.RespondError(c, http.StatusUnauthorized, "UNAUTHORIZED", "authentication is not configured")
			c.Abort()
			return
		}

		tokenStr := extractBearerToken(c.GetHeader("Authorization"))
		if tokenStr == "" {
			ginmw.RespondError(c, http.StatusUnauthorized, "UNAUTHORIZED", "authorization bearer token required")
			c.Abort()
			return
		}

		claims := &ginmw.Claims{}
		token, err := jwt.ParseWithClaims(
			tokenStr,
			claims,
			func(_ *jwt.Token) (any, error) {
				return key, nil
			},
			parserOpts...,
		)
		if err != nil || !token.Valid {
			ginmw.RespondError(c, http.StatusUnauthorized, "UNAUTHORIZED", "invalid or expired token")
			c.Abort()
			return
		}

		// Store under ginmw's canonical context key so ginmw.GetClaims(c) works seamlessly.
		c.Set("claims", claims)
		c.Next()
	}
}

// GenerateHS256Token signs claims with secret using HS256 for ttl without mutating global state.
// Requires an HS256 secret of at least 32 bytes (RFC 7518 Section 3.2).
func GenerateHS256Token(secret []byte, claims *ginmw.Claims, ttl time.Duration) (string, error) {
	if len(bytes.TrimSpace(secret)) < minJWTSecretLength {
		return "", errors.New("server: jwt secret must be at least 32 bytes")
	}
	if claims == nil {
		return "", errors.New("server: claims must not be nil")
	}
	if ttl <= 0 {
		return "", errors.New("server: token ttl must be positive")
	}

	now := time.Now()
	cp := *claims
	cp.IssuedAt = jwt.NewNumericDate(now)
	cp.ExpiresAt = jwt.NewNumericDate(now.Add(ttl))

	token := jwt.NewWithClaims(jwt.SigningMethodHS256, &cp)
	return token.SignedString(bytes.Clone(secret))
}

func extractBearerToken(authHeader string) string {
	scheme, token, found := strings.Cut(strings.TrimSpace(authHeader), " ")
	if !found || !strings.EqualFold(scheme, "bearer") {
		return ""
	}
	return strings.TrimSpace(token)
}
