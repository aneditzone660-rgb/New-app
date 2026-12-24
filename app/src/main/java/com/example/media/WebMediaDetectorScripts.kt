package com.example.media

/**
 * Hardened JavaScript snippets used strictly for reading publicly accessible
 * HTML5 media element attributes on the current page.
 *
 * Includes multi-signal main-video scoring and advertisement filtering:
 * - Skips known ad/tracking hosts and ad/preroll/banner/sponsor containers.
 * - Scores candidates by video dimensions, duration, playback state, controls,
 *   viewport area, and OpenGraph/JSON-LD metadata match so the original video
 *   surfaces first instead of ads or promo loops.
 *
 * Security notes:
 * - Never executes eval() or loads remote scripts.
 * - Never inspects cookies, passwords, auth tokens, or form fields.
 * - Returns plain JSON strings validated on the Kotlin side.
 */
object WebMediaDetectorScripts {

    val MANUAL_SCAN_JS: String = """
        (function() {
          try {
            var results = [];
            var seen = {};
            var hasBlobStream = false;
            var filteredAdsCount = 0;
            var pageTitle = document.title || '';
            var ogImgMeta = document.querySelector('meta[property="og:image"], meta[name="twitter:image"]');
            var pageThumb = ogImgMeta ? (ogImgMeta.content || '') : '';

            var adPattern = /(doubleclick|googlesyndication|googleadservices|imasdk\.googleapis|adservice|amazon-adsystem|exoclick|trafficjunky|juicyads|popads|taboola|outbrain|mgid|criteo|moatads|innovid|spotx|springserve|\/ads\/|\/ad\/|preroll|midroll|postroll|\/vast|vpaid|adserver|sponsor|tracking|telemetry|analytics|beacon|pixel)/i;
            var adDomPattern = /(\bad\b|\bads\b|ad-|ads-|_ad_|advert|preroll|sponsor|promo|banner|overlay-ad|commercial|dfp|gpt-ad)/i;
            var playerDomPattern = /(player|video-js|jwplayer|hls|plyr|video-container|main-video|watch|media-element)/i;

            // Collect metadata URLs for confidence boosting
            var metaUrls = {};
            var metaTags = document.querySelectorAll('meta[property="og:video"], meta[property="og:video:url"], meta[property="og:video:secure_url"], meta[name="twitter:player:stream"]');
            for (var mt = 0; mt < metaTags.length; mt++) {
              if (metaTags[mt].content) metaUrls[metaTags[mt].content.split('#')[0]] = true;
            }

            function isInsideAdContainer(el) {
              var node = el;
              var depth = 0;
              while (node && depth < 6) {
                var cls = (node.className && typeof node.className === 'string') ? node.className : '';
                var id = node.id || '';
                var aria = (node.getAttribute && node.getAttribute('aria-label')) || '';
                if (adDomPattern.test(cls) || adDomPattern.test(id) || adDomPattern.test(aria)) {
                  return true;
                }
                node = node.parentElement;
                depth++;
              }
              return false;
            }

            function isInsidePlayerContainer(el) {
              var node = el;
              var depth = 0;
              while (node && depth < 6) {
                var cls = (node.className && typeof node.className === 'string') ? node.className : '';
                var id = node.id || '';
                if (playerDomPattern.test(cls) || playerDomPattern.test(id)) return true;
                node = node.parentElement;
                depth++;
              }
              return false;
            }

            function pushCandidate(url, kind, title, thumb, width, height, duration, score) {
              if (!url || typeof url !== 'string') return;
              if (url.indexOf('blob:') === 0) { hasBlobStream = true; return; }
              if (url.indexOf('http://') !== 0 && url.indexOf('https://') !== 0) {
                try { url = new URL(url, window.location.href).href; } catch(e) { return; }
              }
              if (url.indexOf('http://') !== 0 && url.indexOf('https://') !== 0) return;
              if (adPattern.test(url)) { filteredAdsCount++; return; }
              var key = url.split('#')[0];
              if (seen[key]) {
                if (score > seen[key].score) {
                  seen[key].score = score;
                  if (width > seen[key].width) seen[key].width = width;
                  if (height > seen[key].height) seen[key].height = height;
                  if (duration > seen[key].duration) seen[key].duration = duration;
                }
                return;
              }
              var entry = {
                url: url,
                kind: kind || 'video',
                title: title || pageTitle,
                thumbnail: thumb || pageThumb,
                width: width || 0,
                height: height || 0,
                duration: isFinite(duration) ? duration : 0,
                score: score || 0
              };
              seen[key] = entry;
              results.push(entry);
            }

            var videos = document.querySelectorAll('video');
            for (var i = 0; i < videos.length; i++) {
              var v = videos[i];
              if (isInsideAdContainer(v)) { filteredAdsCount++; continue; }
              var rect = v.getBoundingClientRect ? v.getBoundingClientRect() : { width: 0, height: 0 };
              var w = v.videoWidth || 0;
              var h = v.videoHeight || 0;
              var dur = isFinite(v.duration) ? v.duration : 0;
              // Skip tiny invisible tracking/background video elements
              if (rect.width > 0 && rect.height > 0 && rect.width < 120 && rect.height < 80) {
                filteredAdsCount++;
                continue;
              }
              // Skip short muted looping decorative clips when video is loaded
              if (v.loop && v.muted && !v.controls && dur > 0 && dur < 10) {
                filteredAdsCount++;
                continue;
              }

              var score = 20;
              if (v.controls) score += 25;
              if (!v.paused && v.currentTime > 0) score += 35;
              if (!v.muted) score += 10;
              if (w >= 640 || h >= 360) score += 25;
              if (w >= 1280 || h >= 720) score += 15;
              if (dur >= 30) score += 20;
              else if (dur > 0 && dur < 8) score -= 15;
              if (rect.width * rect.height > 60000) score += 15;
              if (isInsidePlayerContainer(v)) score += 20;

              var src = v.currentSrc || v.src || '';
              var poster = v.poster || pageThumb;
              if (src) {
                var boost = metaUrls[src.split('#')[0]] ? 40 : 0;
                pushCandidate(src, 'video', pageTitle, poster, w, h, dur, score + boost);
              }
              var sources = v.querySelectorAll('source');
              for (var j = 0; j < sources.length; j++) {
                var sUrl = sources[j].src || '';
                if (sUrl) {
                  var boost2 = metaUrls[sUrl.split('#')[0]] ? 40 : 0;
                  pushCandidate(sUrl, 'video', pageTitle, poster, w, h, dur, score + boost2);
                }
              }
            }

            var audios = document.querySelectorAll('audio');
            for (var k = 0; k < audios.length; k++) {
              var a = audios[k];
              if (isInsideAdContainer(a)) { filteredAdsCount++; continue; }
              var asrc = a.currentSrc || a.src || '';
              var adur = isFinite(a.duration) ? a.duration : 0;
              var ascore = 20 + (a.controls ? 20 : 0) + (!a.paused ? 25 : 0) + (adur > 10 ? 15 : 0);
              if (asrc) pushCandidate(asrc, 'audio', pageTitle, pageThumb, 0, 0, adur, ascore);
              var asources = a.querySelectorAll('source');
              for (var m = 0; m < asources.length; m++) {
                pushCandidate(asources[m].src || '', 'audio', pageTitle, pageThumb, 0, 0, adur, ascore);
              }
            }

            for (var mu = 0; mu < metaTags.length; mu++) {
              var mUrl = metaTags[mu].content || '';
              if (/\.(mp4|webm|m4v|mov|m3u8|mpd)(\?|#|$)/i.test(mUrl)) {
                pushCandidate(mUrl, 'video', pageTitle, pageThumb, 0, 0, 0, 60);
              }
            }

            if (window.performance && window.performance.getEntriesByType) {
              var entries = window.performance.getEntriesByType('resource');
              for (var r = 0; r < entries.length && results.length < 30; r++) {
                var eName = entries[r].name || '';
                if (/\.(mp4|webm|m4v|mov|m3u8|mpd|mp3|m4a)(\?|#|$)/i.test(eName)) {
                  if (adPattern.test(eName)) { filteredAdsCount++; continue; }
                  var kType = /\.(mp3|m4a)(\?|#|$)/i.test(eName) ? 'audio' : 'video';
                  var isPlaylist = /\.(m3u8|mpd)(\?|#|$)/i.test(eName);
                  pushCandidate(eName, kType, pageTitle, pageThumb, 0, 0, 0, isPlaylist ? 45 : 15);
                }
              }
            }

            results.sort(function(a, b) { return (b.score || 0) - (a.score || 0); });

            return JSON.stringify({
              pageUrl: window.location.href,
              title: pageTitle,
              hasBlobStream: hasBlobStream,
              filteredAdsCount: filteredAdsCount,
              items: results.slice(0, 25)
            });
          } catch (err) {
            return JSON.stringify({ pageUrl: '', title: '', hasBlobStream: false, filteredAdsCount: 0, items: [] });
          }
        })();
    """.trimIndent()

    val AUTO_OBSERVER_JS: String = """
        (function() {
          try {
            if (window.self !== window.top) return;
            var loc = (window.location && window.location.protocol) || '';
            if (loc !== 'http:' && loc !== 'https:') return;
            if (window.__kazisMediaObserverInstalled) return;
            window.__kazisMediaObserverInstalled = true;
            var reported = {};
            var adPattern = /(doubleclick|googlesyndication|googleadservices|imasdk\.googleapis|adservice|amazon-adsystem|exoclick|trafficjunky|juicyads|popads|taboola|outbrain|mgid|criteo|moatads|innovid|spotx|springserve|\/ads\/|\/ad\/|preroll|midroll|postroll|\/vast|vpaid|adserver|sponsor|tracking|telemetry|analytics|beacon|pixel)/i;
            var adDomPattern = /(\bad\b|\bads\b|ad-|ads-|_ad_|advert|preroll|sponsor|promo|banner|overlay-ad|commercial|dfp|gpt-ad)/i;

            function isAdElement(el) {
              var node = el;
              var depth = 0;
              while (node && depth < 6) {
                var cls = (node.className && typeof node.className === 'string') ? node.className : '';
                var id = node.id || '';
                if (adDomPattern.test(cls) || adDomPattern.test(id)) return true;
                node = node.parentElement;
                depth++;
              }
              var rect = el.getBoundingClientRect ? el.getBoundingClientRect() : { width: 0, height: 0 };
              if (rect.width > 0 && rect.height > 0 && rect.width < 120 && rect.height < 80) return true;
              if (el.loop && el.muted && !el.controls && isFinite(el.duration) && el.duration > 0 && el.duration < 10) return true;
              return false;
            }

            function reportMedia(url, kind, poster, width, height, duration) {
              if (!window.KazisMediaBridge || !url) return;
              if (url.indexOf('blob:') === 0) return;
              if (url.indexOf('http://') !== 0 && url.indexOf('https://') !== 0) {
                try { url = new URL(url, window.location.href).href; } catch(e) { return; }
              }
              if (url.indexOf('http://') !== 0 && url.indexOf('https://') !== 0) return;
              if (adPattern.test(url)) return;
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
              var maxVideos = Math.min(videos.length, 40);
              for (var i = 0; i < maxVideos; i++) {
                var v = videos[i];
                if (isAdElement(v)) continue;
                var src = v.currentSrc || v.src || '';
                if (src) reportMedia(src, 'video', v.poster || '', v.videoWidth || 0, v.videoHeight || 0, v.duration || 0);
                var sources = v.querySelectorAll('source');
                for (var j = 0; j < Math.min(sources.length, 10); j++) {
                  if (sources[j].src) reportMedia(sources[j].src, 'video', v.poster || '', v.videoWidth || 0, v.videoHeight || 0, v.duration || 0);
                }
              }
              var audios = document.querySelectorAll('audio');
              var maxAudios = Math.min(audios.length, 30);
              for (var k = 0; k < maxAudios; k++) {
                var a = audios[k];
                if (isAdElement(a)) continue;
                var asrc = a.currentSrc || a.src || '';
                if (asrc) reportMedia(asrc, 'audio', '', 0, 0, a.duration || 0);
              }
            }

            scanNode();
            document.addEventListener('play', function(e) {
              var t = e.target;
              if (t && (t.tagName === 'VIDEO' || t.tagName === 'AUDIO') && !isAdElement(t)) {
                var src = t.currentSrc || t.src || '';
                if (src) reportMedia(src, t.tagName === 'AUDIO' ? 'audio' : 'video', t.poster || '', t.videoWidth || 0, t.videoHeight || 0, t.duration || 0);
              }
            }, true);

            var timer = null;
            var obs = new MutationObserver(function() {
              if (timer) return;
              timer = setTimeout(function() { timer = null; scanNode(); }, 1000);
            });
            if (document.body || document.documentElement) {
              obs.observe(document.body || document.documentElement, { childList: true, subtree: true, attributes: true, attributeFilter: ['src'] });
            }
          } catch(e) {}
        })();
    """.trimIndent()
}
