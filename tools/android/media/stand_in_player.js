// Stands in for YouTube's own script, which refuses build machines. It answers
// to the same names (YT.Player, onReady, onStateChange…) but plays a local clip
// the way YouTube does: VP9 or H.264 with sound, fed piece by piece through
// Media Source Extensions. For the emulator check only.
(function () {
  var base = document.currentScript.src.replace(/[^/]*$/, '');
  function Player(id, o) {
    var self = this, box = document.getElementById(id), v = document.createElement('video'), state = -1, stalls = 0;
    v.id = id; v.style.background = '#000'; // the page's own rules for #p size it, as they do YouTube's frame v.setAttribute('playsinline', '');
    box.parentNode.replaceChild(v, box);
    function say(s) { if (s === state) return; state = s; o.events.onStateChange({ data: s, target: self }); }
    function load(name, at) {
      var vp9 = name.indexOf('h264') < 0;
      // Picture and sound arrive separately, as YouTube sends them.
      var parts = vp9 ? [['clip-vp9-video.webm', 'video/webm; codecs="vp09.00.30.08"'], ['clip-opus.webm', 'audio/webm; codecs="opus"']]
                      : [['clip-h264-video.mp4', 'video/mp4; codecs="avc1.64001e"'], ['clip-aac.mp4', 'audio/mp4; codecs="mp4a.40.2"']];
      console.log('STANDIN load ' + name + ' supported ' + parts.map(function (x) { return MediaSource.isTypeSupported(x[1]); }));
      say(-1); say(3);
      Promise.all(parts.map(function (x) { return fetch(base + x[0]).then(function (r) { return r.arrayBuffer(); }); })).then(function (files) {
        var ms = new MediaSource(), left = parts.length;
        v.src = URL.createObjectURL(ms);
        ms.addEventListener('sourceopen', function () {
          var buffers = parts.map(function (x) { return ms.addSourceBuffer(x[1]); });
          buffers.forEach(function (sb, k) {
            var n = 0, piece = 65536, data = files[k];
            function more() { if (n >= data.byteLength) { if (n < 1e12 && --left === 0) ms.endOfStream(); n = 1e12; return; } var from = n; n += piece; sb.appendBuffer(data.slice(from, from + piece)); }
            sb.addEventListener('updateend', function () { if (n < 1e12) more(); }); more();
          });
          v.currentTime = at || 0;
          var p = v.play(); if (p) p.catch(function (e) { console.log('STANDIN refused ' + e.name); if (o.events.onAutoplayBlocked) o.events.onAutoplayBlocked({}); });
        });
      }).catch(function (e) { console.log('STANDIN failed ' + e); o.events.onError({ data: 5 }); });
    }
    v.addEventListener('playing', function () { say(1); });
    // Starts over at the end without a word, so one short clip can play for as long as the check needs.
    v.addEventListener('ended', function () { v.currentTime = 0; v.play(); });
    v.addEventListener('pause', function () { if (!v.ended) say(2); });
    v.addEventListener('waiting', function () { stalls++; say(3); });
    v.addEventListener('error', function () { console.log('STANDIN media error ' + (v.error && v.error.message)); o.events.onError({ data: 5 }); });
    this.playVideo = function () { v.play(); }; this.pauseVideo = function () { v.pause(); };
    this.loadVideoById = function (x) { load(x.videoId, x.startSeconds); };
    this.getPlayerState = function () { return state; }; this.getCurrentTime = function () { return v.currentTime; }; this.getDuration = function () { return v.duration || 0; };
    this.setVolume = function (n) { v.volume = n / 100; console.log('STANDIN volume ' + n); };
    var before = null;
    setInterval(function () {
      var q = v.getVideoPlaybackQuality(), now = { t: performance.now(), f: q.totalVideoFrames, d: q.droppedVideoFrames, at: v.currentTime };
      if (before) console.log('STANDIN seconds ' + ((now.t - before.t) / 1000).toFixed(1) + ' frames ' + (now.f - before.f) + ' dropped ' + (now.d - before.d) + ' stalls ' + stalls + ' volume ' + Math.round(v.volume * 100) + ' muted ' + v.muted + ' at ' + now.at.toFixed(1) + ' paused ' + v.paused + ' size ' + v.videoWidth + 'x' + v.videoHeight);
      before = now;
    }, 2000);
    setTimeout(function () { o.events.onReady({ target: self }); load(o.videoId, 0); }, 50);
  }
  window.YT = { Player: Player };
  setTimeout(function () { window.onYouTubeIframeAPIReady(); }, 0);
})();
