package api

import "net/http"

// castReceiverOrigin is the origin of Google's Default Media Receiver, the web page a Google Cast device runs to
// play the HLS stream a phone hands it.
const castReceiverOrigin = "https://www.gstatic.com"

// castReceiverCORS lets the Google Cast receiver read the playback stream: playlists, segments and subtitles. The
// session ID in the URL still authorizes the request; other routes stay closed to this origin.
func castReceiverCORS(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Header.Get("Origin") != castReceiverOrigin {
			next.ServeHTTP(w, r)
			return
		}
		h := w.Header()
		h.Set("Access-Control-Allow-Origin", castReceiverOrigin)
		h.Set("Access-Control-Expose-Headers", "Content-Length, Content-Range, Accept-Ranges")
		if r.Method == http.MethodOptions && r.Header.Get("Access-Control-Request-Method") != "" {
			h.Set("Access-Control-Allow-Methods", "GET")
			h.Set("Access-Control-Allow-Headers", "Content-Type, Range")
			h.Set("Access-Control-Max-Age", "600")
			w.WriteHeader(http.StatusNoContent)
			return
		}
		next.ServeHTTP(w, r)
	})
}
