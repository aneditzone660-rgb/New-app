package com.example.media

/**
 * Minimal, hardened JavaScript snippets used strictly for reading publicly accessible
 * HTML5 media element attributes on the current page.
 *
 * Security notes:
 * - Never executes eval() or loads remote scripts.
 * - Never inspects cookies, passwords, auth tokens, or form fields.
 * - Returns plain JSON strings validated on the Kotlin side.
 */
object WebMediaDetectorScripts {

    /**
     * One-shot manual inspection script invoked when the user taps "Detect" in the browser.
     * Also returns a compact JSON payload when executed via WebView.evaluateJavascript().
     */
    val MANUAL_SCAN_JS: String = """
        (function() {
          try {
            var results = [];
            var seen = {};
            var pageTitle = document.title || '';
            var ogImgMeta = document.querySelector('meta[property="og:image"], meta[name="twitter:image"]');
            var pageThumb = ogImgMeta ? (ogImgMeta.content || '') : '';

            function pushCandidate(url, kind, title, thumb, width, height, duration) {
              if (!url || typeof url !== 'string') return;
              if (url.indexOf('http://') !== 0 && url.indexOf('https://') !== 0) {
                try { url = new URL(url, window.location.href).href; } catch(e) { return; }
              }
              if (url.indexOf('http://') !== 0 && url.indexOf('https://') !== 0) return;
              var key = url.split('#')[0];
              if (seen[key]) return;
              seen[key] = true;
              results.push({
                url: url,
                kind: kind || 'video',
                title: title || pageTitle,
                thumbnail: thumb || pageThumb,
                width: width || 0,
                height: height || 0,
                duration: isFinite(duration) ? duration : 0
              });
            }

            var videos = document.querySelectorAll('video');
            for (var i = 0; i < videos.length; i++) {
              var v = videos[i];
              var src = v.currentSrc || v.src || '';
              var poster = v.poster || pageThumb;
              if (src) {
                pushCandidate(src, 'video', pageTitle, poster, v.videoWidth || 0, v.videoHeight || 0, v.duration || 0);
              }
              var sources = v.querySelectorAll('source');
              for (var j = 0; j < sources.length; j++) {
                pushCandidate(sources[j].src || '', 'video', pageTitle, poster, v.videoWidth || 0, v.videoHeight || 0, v.duration || 0);
              }
            }

            var audios = document.querySelectorAll('audio');
            for (var k = 0; k < audios.length; k++) {
              var a = audios[k];
              var asrc = a.currentSrc || a.src || '';
              if (asrc) {
                pushCandidate(asrc, 'audio', pageTitle, pageThumb, 0, 0, a.duration || 0);
              }
              var asources = a.querySelectorAll('source');
              for (var m = 0; m < asources.length; m++) {
                pushCandidate(asources[m].src || '', 'audio', pageTitle, pageThumb, 0, 0, a.duration || 0);
              }
            }

            var metas = document.querySelectorAll('meta[property="og:video"], meta[property="og:video:url"], meta[property="og:video:secure_url"], meta[name="twitter:player:stream"]');
            for (var n = 0; n < metas.length; n++) {
              pushCandidate(metas[n].content || '', 'video', pageTitle, pageThumb, 0, 0, 0);
            }

            if (window.performance && window.performance.getEntriesByType) {
              var entries = window.performance.getEntriesByType('resource');
              for (var r = 0; r < entries.length && results.length < 30; r++) {
                var eName = entries[r].name || '';
                if (/\.(mp4|webm|m4v|mov|m3u8|mpd|mp3|m4a)(\?|#|$)/i.test(eName)) {
                  var kType = /\.(mp3|m4a)(\?|#|$)/i.test(eName) ? 'audio' : 'video';
                  pushCandidate(eName, kType, pageTitle, pageThumb, 0, 0, 0);
                }
              }
            }

            return JSON.stringify({ pageUrl: window.location.href, title: pageTitle, items: results.slice(0, 30) });
          } catch (err) {
            return JSON.stringify({ pageUrl: '', title: '', items: [] });
          }
        })();
    """.trimIndent()

    /**
     * Lightweight DOM observer that notifies the validated native bridge whenever
     * dynamically loaded <video> or <audio> elements appear or change src.
     */
    val AUTO_OBSERVER_JS: String = """
        (function() {
          if (window.__kazisMediaObserverInstalled) return;
          window.__kazisMediaObserverInstalled = true;
          var reported = {};

          function reportMedia(url, kind, poster, width, height, duration) {
            if (!window.KazisMediaBridge || !url) return;
            if (url.indexOf('http://') !== 0 && url.indexOf('https://') !== 0) {
              try { url = new URL(url, window.location.href).href; } catch(e) { return; }
            }
            if (url.indexOf('http://') !== 0 && url.indexOf('https://') !== 0) return;
            var key = url.split('#')[0];
            if (reported[key]) return;
            reported[key] = true;
            try {
              window.KazisMediaBridge.onMediaCandidate(JSON.stringify({
                url: url,
                pageUrl: window.location.href,
                title: document.title || '',
                kind: kind || 'video',
                thumbnail: poster || '',
                width: width || 0,
                height: height || 0,
                duration: isFinite(duration) ? duration : 0
              }));
            } catch(e) {}
          }

          function scanNode() {
            var videos = document.querySelectorAll('video');
            for (var i = 0; i < videos.length; i++) {
              var v = videos[i];
              var src = v.currentSrc || v.src || '';
              if (src) reportMedia(src, 'video', v.poster || '', v.videoWidth || 0, v.videoHeight || 0, v.duration || 0);
              var sources = v.querySelectorAll('source');
              for (var j = 0; j < sources.length; j++) {
                if (sources[j].src) reportMedia(sources[j].src, 'video', v.poster || '', v.videoWidth || 0, v.videoHeight || 0, v.duration || 0);
              }
            }
            var audios = document.querySelectorAll('audio');
            for (var k = 0; k < audios.length; k++) {
              var a = audios[k];
              var asrc = a.currentSrc || a.src || '';
              if (asrc) reportMedia(asrc, 'audio', '', 0, 0, a.duration || 0);
            }
          }

          scanNode();
          document.addEventListener('play', function(e) {
            var t = e.target;
            if (t && (t.tagName === 'VIDEO' || t.tagName === 'AUDIO')) {
              var src = t.currentSrc || t.src || '';
              if (src) reportMedia(src, t.tagName === 'AUDIO' ? 'audio' : 'video', t.poster || '', t.videoWidth || 0, t.videoHeight || 0, t.duration || 0);
            }
          }, true);

          var timer = null;
          var obs = new MutationObserver(function() {
            if (timer) return;
            timer = setTimeout(function() { timer = null; scanNode(); }, 700);
          });
          if (document.documentElement) {
            obs.observe(document.documentElement, { childList: true, subtree: true, attributes: true, attributeFilter: ['src'] });
          }
        })();
    """.trimIndent()
}
