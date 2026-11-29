package server

import (
	"bytes"
	"compress/gzip"
	"io"
	"math"
	"net/http"
	"strconv"
	"strings"
	"sync"

	"github.com/andybalholm/brotli"
	"github.com/gin-gonic/gin"
)

const (
	defaultBrotliLevel    = 4
	brotliLGWin           = 18
	maxBrotliLevel        = brotli.BestCompression
	maxPooledBrotliBytes  = 256 << 10
	maxPooledBufferCap    = 256 << 10
	minCompressBufPreSize = 256
)

// CompressionConfig tunes response compression thresholds, level, and buffer limits.
type CompressionConfig struct {
	// MinSizeBytes skips compression for responses smaller than this byte count (default 0).
	MinSizeBytes int
	// MaxBufferBytes caps in-memory buffering before streaming uncompressed (default 8 MiB).
	MaxBufferBytes int
	// BrotliLevel configures Brotli compression quality (defaults to 4, clamped to [0, 11]).
	BrotliLevel int
}

var (
	brotliPools    [maxBrotliLevel + 1]sync.Pool
	gzipWriterPool = sync.Pool{
		New: func() any {
			return gzip.NewWriter(io.Discard)
		},
	}
	compressBufPool = sync.Pool{
		New: func() any {
			return new(bytes.Buffer)
		},
	}
)

func init() {
	for lvl := range len(brotliPools) {
		quality := lvl
		brotliPools[quality] = sync.Pool{
			New: func() any {
				return brotli.NewWriterOptions(io.Discard, brotli.WriterOptions{
					Quality: quality,
					LGWin:   brotliLGWin,
				})
			},
		}
	}
}

func getPooledBuffer(hint int) *bytes.Buffer {
	buf := compressBufPool.Get().(*bytes.Buffer)
	buf.Reset()
	if hint > 0 && hint <= maxPooledBufferCap && buf.Cap() < hint {
		buf.Grow(hint)
	}
	return buf
}

func putPooledBuffer(buf *bytes.Buffer) {
	if buf == nil {
		return
	}
	if buf.Cap() > maxPooledBufferCap {
		return
	}
	buf.Reset()
	compressBufPool.Put(buf)
}

type bufferedResponseWriter struct {
	gin.ResponseWriter
	buf         *bytes.Buffer
	status      int
	wroteHeader bool
	maxBytes    int
	overflowed  bool
	passthrough bool
	totalSize   int
	onFlush     func()
}

func newBufferedResponseWriter(w gin.ResponseWriter, maxBytes int) *bufferedResponseWriter {
	return &bufferedResponseWriter{
		ResponseWriter: w,
		buf:            getPooledBuffer(0),
		status:         http.StatusOK,
		maxBytes:       maxBytes,
	}
}

func (w *bufferedResponseWriter) release() {
	if w.buf != nil {
		putPooledBuffer(w.buf)
		w.buf = nil
	}
}

func (w *bufferedResponseWriter) bodyBytes() []byte {
	if w.buf == nil {
		return nil
	}
	return w.buf.Bytes()
}

func (w *bufferedResponseWriter) bufLen() int {
	if w.buf == nil {
		return 0
	}
	return w.buf.Len()
}

// Unwrap exposes the underlying http.ResponseWriter for http.NewResponseController.
func (w *bufferedResponseWriter) Unwrap() http.ResponseWriter {
	return w.ResponseWriter
}

func (w *bufferedResponseWriter) WriteHeader(code int) {
	if w.wroteHeader {
		return
	}
	w.status = code
	w.wroteHeader = true
	if isEventStreamContentType(w.Header().Get("Content-Type")) {
		_ = w.flushToOrig()
	}
}

func (w *bufferedResponseWriter) WriteHeaderNow() {
	if !w.wroteHeader {
		w.WriteHeader(http.StatusOK)
	}
}

func (w *bufferedResponseWriter) Write(data []byte) (int, error) {
	if !w.wroteHeader {
		w.WriteHeader(http.StatusOK)
	}
	if w.passthrough || w.overflowed {
		n, err := w.ResponseWriter.Write(data)
		w.totalSize += n
		return n, err
	}
	if w.maxBytes > 0 && w.bufLen()+len(data) > w.maxBytes {
		w.overflowed = true
		if err := w.flushToOrig(); err != nil {
			return 0, err
		}
		n, err := w.ResponseWriter.Write(data)
		w.totalSize += n
		return n, err
	}
	if w.buf == nil {
		w.buf = getPooledBuffer(len(data))
	}
	n, err := w.buf.Write(data)
	w.totalSize += n
	return n, err
}

func (w *bufferedResponseWriter) WriteString(s string) (int, error) {
	if !w.wroteHeader {
		w.WriteHeader(http.StatusOK)
	}
	if w.passthrough || w.overflowed {
		n, err := w.ResponseWriter.WriteString(s)
		w.totalSize += n
		return n, err
	}
	if w.maxBytes > 0 && w.bufLen()+len(s) > w.maxBytes {
		w.overflowed = true
		if err := w.flushToOrig(); err != nil {
			return 0, err
		}
		n, err := w.ResponseWriter.WriteString(s)
		w.totalSize += n
		return n, err
	}
	if w.buf == nil {
		w.buf = getPooledBuffer(len(s))
	}
	n, err := w.buf.WriteString(s)
	w.totalSize += n
	return n, err
}

func (w *bufferedResponseWriter) Flush() {
	if !w.passthrough && isEventStreamContentType(w.Header().Get("Content-Type")) {
		_ = w.flushToOrig()
	}
	if w.passthrough || w.overflowed {
		w.ResponseWriter.Flush()
	}
}

func (w *bufferedResponseWriter) flushToOrig() error {
	if w.passthrough {
		return nil
	}
	w.passthrough = true
	if w.onFlush != nil {
		fn := w.onFlush
		w.onFlush = nil
		fn()
	}
	w.ResponseWriter.WriteHeader(w.status)
	var writeErr error
	if w.buf != nil {
		if w.buf.Len() > 0 {
			_, writeErr = w.ResponseWriter.Write(w.buf.Bytes())
		}
		// Return <= 256 KiB buffers to pool and drop oversized buffers immediately
		// so huge responses never pin multi-megabyte backing arrays.
		putPooledBuffer(w.buf)
		w.buf = nil
	}
	return writeErr
}

func (w *bufferedResponseWriter) Status() int {
	return w.status
}

func (w *bufferedResponseWriter) Size() int {
	return w.totalSize
}

func (w *bufferedResponseWriter) Written() bool {
	return w.wroteHeader
}

// CompressionMiddleware negotiates pooled Brotli ("br", level 4, LGWin 18) or gzip ("gzip")
// compression with an 8 MiB buffer cap, skipping metrics, SSE streams, and HEAD requests.
func CompressionMiddleware() gin.HandlerFunc {
	return CompressionMiddlewareWithConfig(CompressionConfig{})
}

// CompressionMiddlewareWithConfig creates a CompressionMiddleware with custom size/level bounds.
func CompressionMiddlewareWithConfig(cfg CompressionConfig) gin.HandlerFunc {
	maxBuf := cfg.MaxBufferBytes
	if maxBuf <= 0 {
		maxBuf = DefaultMaxBufferBytes
	}
	minSize := cfg.MinSizeBytes
	if minSize < 0 {
		minSize = 0
	}
	level := cfg.BrotliLevel
	if level <= 0 {
		level = defaultBrotliLevel
	} else if level > maxBrotliLevel {
		level = maxBrotliLevel
	}

	return func(c *gin.Context) {
		if c.Request.URL.Path == "/metrics" ||
			strings.HasPrefix(c.Request.URL.Path, "/api/v1/streams/") ||
			c.Request.Method == http.MethodHead ||
			isEventStreamContentType(c.GetHeader("Accept")) {
			c.Next()
			return
		}

		appendVary(c.Writer.Header(), "Accept-Encoding")

		enc := negotiateEncoding(c.GetHeader("Accept-Encoding"))
		if enc == "" {
			c.Next()
			return
		}

		orig := c.Writer
		bw := newBufferedResponseWriter(orig, maxBuf)
		c.Writer = bw
		completed := false
		defer func() {
			bw.release()
			if !completed {
				c.Writer = orig
			}
		}()

		c.Next()
		completed = true
		c.Writer = orig

		if bw.passthrough || bw.overflowed {
			return
		}

		status := bw.Status()
		body := bw.bodyBytes()

		if !bodyAllowedForStatus(status) ||
			len(body) == 0 ||
			len(body) < minSize ||
			orig.Header().Get("Content-Encoding") != "" ||
			isEventStreamContentType(orig.Header().Get("Content-Type")) {
			if status == http.StatusNotModified {
				weakenETag(orig.Header())
			}
			if bw.wroteHeader || len(body) > 0 {
				orig.WriteHeader(status)
			}
			if len(body) > 0 && bodyAllowedForStatus(status) {
				_, _ = orig.Write(body)
			}
			return
		}

		outHint := max(len(body)/3, minCompressBufPreSize)
		out := getPooledBuffer(outHint)
		defer putPooledBuffer(out)

		if err := compressInto(out, enc, body, level); err != nil {
			if bw.wroteHeader || len(body) > 0 {
				orig.WriteHeader(status)
			}
			_, _ = orig.Write(body)
			return
		}

		orig.Header().Set("Content-Encoding", enc)
		orig.Header().Del("Content-Length")
		weakenETag(orig.Header())
		orig.WriteHeader(status)
		_, _ = orig.Write(out.Bytes())
	}
}

func compressInto(dst *bytes.Buffer, encoding string, raw []byte, brotliLevel int) error {
	switch encoding {
	case "br":
		if brotliLevel < 0 {
			brotliLevel = defaultBrotliLevel
		} else if brotliLevel > maxBrotliLevel {
			brotliLevel = maxBrotliLevel
		}
		if len(raw) <= maxPooledBrotliBytes {
			bw := brotliPools[brotliLevel].Get().(*brotli.Writer)
			bw.Reset(dst)
			if _, err := bw.Write(raw); err != nil {
				_ = bw.Close()
				return err
			}
			if err := bw.Close(); err != nil {
				return err
			}
			bw.Reset(io.Discard)
			brotliPools[brotliLevel].Put(bw)
			return nil
		}
		// Never pool Brotli writers used on >256 KiB payloads so large internal
		// buffers are reclaimed by GC instead of retained in sync.Pool.
		bw := brotli.NewWriterOptions(dst, brotli.WriterOptions{
			Quality: brotliLevel,
			LGWin:   brotliLGWin,
		})
		if _, err := bw.Write(raw); err != nil {
			_ = bw.Close()
			return err
		}
		return bw.Close()
	case "gzip":
		gw := gzipWriterPool.Get().(*gzip.Writer)
		gw.Reset(dst)
		if _, err := gw.Write(raw); err != nil {
			_ = gw.Close()
			return err
		}
		if err := gw.Close(); err != nil {
			return err
		}
		gw.Reset(io.Discard)
		gzipWriterPool.Put(gw)
		return nil
	default:
		_, err := dst.Write(raw)
		return err
	}
}

func isEventStreamContentType(ct string) bool {
	return strings.Contains(strings.ToLower(ct), "text/event-stream")
}

func bodyAllowedForStatus(status int) bool {
	switch {
	case status >= 100 && status <= 199:
		return false
	case status == http.StatusNoContent:
		return false
	case status == http.StatusNotModified:
		return false
	default:
		return true
	}
}

func weakenETag(h http.Header) {
	if etag := h.Get("ETag"); etag != "" && !strings.HasPrefix(etag, "W/") {
		h.Set("ETag", "W/"+etag)
	}
}

func appendVary(h http.Header, value string) {
	vals := h.Values("Vary")
	if len(vals) == 0 {
		h.Set("Vary", value)
		return
	}
	if len(vals) == 1 && !strings.Contains(vals[0], ",") {
		trimmed := strings.TrimSpace(vals[0])
		if trimmed == "" {
			h.Set("Vary", value)
			return
		}
		if strings.EqualFold(trimmed, value) {
			return
		}
		h.Set("Vary", trimmed+", "+value)
		return
	}
	existing := make([]string, 0, 4)
	seen := make(map[string]struct{}, 4)
	for _, raw := range vals {
		for raw != "" {
			var tok string
			tok, raw, _ = strings.Cut(raw, ",")
			trimmed := strings.TrimSpace(tok)
			if trimmed == "" {
				continue
			}
			lower := strings.ToLower(trimmed)
			if _, ok := seen[lower]; !ok {
				seen[lower] = struct{}{}
				existing = append(existing, trimmed)
			}
		}
	}
	if _, ok := seen[strings.ToLower(value)]; !ok {
		existing = append(existing, value)
	}
	h.Set("Vary", strings.Join(existing, ", "))
}

func negotiateEncoding(acceptEncoding string) string {
	rem := strings.TrimSpace(acceptEncoding)
	if rem == "" {
		return ""
	}
	brQ := -1.0
	gzipQ := -1.0
	identityQ := -1.0
	wildcardQ := -1.0

	for rem != "" {
		var part string
		part, rem, _ = strings.Cut(rem, ",")
		part = strings.TrimSpace(part)
		if part == "" {
			continue
		}
		codingRaw, params, hasParams := strings.Cut(part, ";")
		coding := strings.ToLower(strings.TrimSpace(codingRaw))
		q := 1.0
		valid := true
		for hasParams && params != "" {
			var param string
			param, params, _ = strings.Cut(params, ";")
			k, v, found := strings.Cut(param, "=")
			if !found {
				continue
			}
			if strings.EqualFold(strings.TrimSpace(k), "q") {
				parsed, err := strconv.ParseFloat(strings.TrimSpace(v), 64)
				if err != nil || math.IsNaN(parsed) || math.IsInf(parsed, 0) || parsed < 0 || parsed > 1 {
					valid = false
					break
				}
				q = parsed
			}
		}
		if !valid {
			continue
		}
		switch coding {
		case "br":
			if q > brQ {
				brQ = q
			}
		case "gzip":
			if q > gzipQ {
				gzipQ = q
			}
		case "identity":
			if q > identityQ {
				identityQ = q
			}
		case "*":
			if q > wildcardQ {
				wildcardQ = q
			}
		}
	}

	if brQ < 0 && wildcardQ >= 0 {
		brQ = wildcardQ
	}
	if gzipQ < 0 && wildcardQ >= 0 {
		gzipQ = wildcardQ
	}

	bestEnc := ""
	bestQ := 0.0
	if brQ > bestQ {
		bestEnc = "br"
		bestQ = brQ
	}
	if gzipQ > bestQ {
		bestEnc = "gzip"
		bestQ = gzipQ
	}
	if bestEnc == "" {
		return ""
	}
	if identityQ > bestQ {
		return ""
	}
	return bestEnc
}
