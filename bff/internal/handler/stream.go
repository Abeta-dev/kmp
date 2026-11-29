package handler

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"log/slog"
	"net/http"
	"strconv"
	"strings"
	"time"

	"github.com/abeta-dev/go-libs/apperror"
	"github.com/abeta-dev/kmp/bff/internal/usecase"
	"github.com/abeta-dev/kmp/bff/pkg/sdui/server"
	"github.com/gin-gonic/gin"
)

const defaultSSEFrameWriteTimeout = 15 * time.Second

type builtInStreamProvider struct{}

func (builtInStreamProvider) Stream(_ context.Context, streamID string, lastEventID string) ([]server.StreamEvent, bool, error) {
	id := strings.TrimSpace(streamID)
	if id == "" {
		return nil, false, apperror.BadRequest("stream_id must not be empty")
	}
	switch id {
	case "ai-assistant", "order-live", "sync-status":
	default:
		return nil, false, nil
	}

	patches, err := usecase.BuildStreamPatches(id)
	if err != nil {
		return nil, false, err
	}

	lastID := parseLastEventID(lastEventID)
	if lastID >= len(patches) {
		return []server.StreamEvent{}, true, nil
	}

	events := make([]server.StreamEvent, 0, len(patches)-lastID)
	for i := lastID; i < len(patches); i++ {
		events = append(events, server.StreamEvent{
			ID:    strconv.Itoa(i + 1),
			Event: "delta",
			Patch: patches[i],
		})
	}
	return events, true, nil
}

func (h *bffHandler) streamDeltas(c *gin.Context) {
	streamID := strings.TrimSpace(c.Param("streamId"))
	if streamID == "" {
		respondDomainError(c, apperror.BadRequest("stream_id must not be empty"))
		return
	}

	provider := h.streamProvider
	if provider == nil {
		provider = builtInStreamProvider{}
	}

	// Derive a combined context that cancels on either client disconnect or server shutdown
	// BEFORE invoking provider.Stream so blocking providers unblock cleanly on shutdown.
	streamCtx, cancelStream := context.WithCancel(c.Request.Context())
	defer cancelStream()
	if h.shutdownCtx != nil {
		if h.shutdownCtx.Err() != nil {
			cancelStream()
		} else {
			stop := context.AfterFunc(h.shutdownCtx, cancelStream)
			defer stop()
		}
	}

	// Clear write deadline BEFORE calling provider.Stream so http.Server.WriteTimeout
	// never kills slow initial stream setup. Unwrap Gin's ResponseWriter wrapper so
	// http.ResponseController.Flush invokes the underlying FlushError() error directly
	// instead of Gin's error-swallowing http.Flusher.Flush().
	rc := http.NewResponseController(unwrapForResponseController(c.Writer))
	_ = rc.SetWriteDeadline(time.Time{})

	lastEventID := strings.TrimSpace(c.GetHeader("Last-Event-ID"))
	events, found, err := provider.Stream(streamCtx, streamID, lastEventID)
	if err != nil {
		respondDomainError(c, err)
		return
	}
	if !found {
		respondDomainError(c, apperror.NotFound("stream not found: "+streamID))
		return
	}
	if len(events) == 0 {
		c.Status(http.StatusNoContent)
		return
	}

	c.Header("Content-Type", "text/event-stream; charset=utf-8")
	c.Header("Cache-Control", "no-cache, no-transform")
	c.Header("X-Accel-Buffering", "no")
	if c.Request.ProtoMajor == 1 {
		c.Header("Connection", "keep-alive")
	}
	c.Status(http.StatusOK)
	c.Writer.WriteHeaderNow()

	frameTimeout := h.frameWriteTimeout()

	if h.isStreamCancelled(streamCtx) {
		_ = rc.SetWriteDeadline(time.Now().Add(frameTimeout))
		_ = flushSSE(rc)
		return
	}
	_ = rc.SetWriteDeadline(time.Now().Add(frameTimeout))
	if _, writeErr := ioWriteString(c.Writer, "retry: 2000\n\n"); writeErr != nil {
		h.log.Warn("failed to write SSE retry directive", slog.String("stream_id", streamID), slog.Any("error", writeErr))
		return
	}
	if flushErr := flushSSE(rc); flushErr != nil {
		h.log.Warn("failed to flush SSE retry directive", slog.String("stream_id", streamID), slog.Any("error", flushErr))
		return
	}

	for i, ev := range events {
		if h.isStreamCancelled(streamCtx) {
			return
		}
		evID := strings.TrimSpace(ev.ID)
		if evID == "" {
			evID = strconv.Itoa(i + 1)
		}
		evName := strings.TrimSpace(ev.Event)
		if evName == "" {
			evName = "delta"
		}
		payload, marshalErr := json.Marshal(ev.Patch)
		if marshalErr != nil {
			h.log.Error("failed to marshal SSE delta patch", slog.String("stream_id", streamID), slog.Any("error", marshalErr))
			return
		}
		_ = rc.SetWriteDeadline(time.Now().Add(frameTimeout))
		if _, writeErr := fmt.Fprintf(c.Writer, "id: %s\nevent: %s\ndata: %s\n\n", evID, evName, payload); writeErr != nil {
			h.log.Warn("failed to write SSE frame", slog.String("stream_id", streamID), slog.String("event_id", evID), slog.Any("error", writeErr))
			return
		}
		if flushErr := flushSSE(rc); flushErr != nil {
			h.log.Warn("failed to flush SSE frame", slog.String("stream_id", streamID), slog.String("event_id", evID), slog.Any("error", flushErr))
			return
		}
	}
}

func (h *bffHandler) frameWriteTimeout() time.Duration {
	if h.sseWriteTimeout > 0 {
		return h.sseWriteTimeout
	}
	return defaultSSEFrameWriteTimeout
}

func unwrapForResponseController(w http.ResponseWriter) http.ResponseWriter {
	cur := w
	for {
		if _, ok := cur.(interface{ FlushError() error }); ok {
			return cur
		}
		u, ok := cur.(interface{ Unwrap() http.ResponseWriter })
		if !ok {
			return cur
		}
		next := u.Unwrap()
		if next == nil || next == cur {
			return cur
		}
		cur = next
	}
}

func flushSSE(rc *http.ResponseController) error {
	if err := rc.Flush(); err != nil && !errors.Is(err, http.ErrNotSupported) {
		return err
	}
	return nil
}

func (h *bffHandler) isStreamCancelled(reqCtx context.Context) bool {
	if reqCtx.Err() != nil {
		return true
	}
	if h.shutdownCtx != nil && h.shutdownCtx.Err() != nil {
		return true
	}
	return false
}

func ioWriteString(w http.ResponseWriter, s string) (int, error) {
	return w.Write([]byte(s))
}

func parseLastEventID(raw string) int {
	trimmed := strings.TrimSpace(raw)
	if trimmed == "" {
		return 0
	}
	n, err := strconv.Atoi(trimmed)
	if err != nil || n < 0 {
		return 0
	}
	return n
}
