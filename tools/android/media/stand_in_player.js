// Stands in for YouTube's own script, which refuses build machines. It answers
// to the same names (YT.Player, onReady, onStateChange…) but plays a local clip
// the way YouTube does: VP9 or H.264 with sound, fed piece by piece through
// Media Source Extensions. For the emulator check only.
(function () {
  var base = document.currentScript.src.replace(/[^/]*$/, '');
  function Player(id, o) {
    var self = this, box = document.getElementById(id), v = document.createElement('video'), state = -1, stalls = 0;
    v.id = id; v.style.cssText = 'position:absolute;left:0;top:0;width:100%;height:100%;background:#000'; v.setAttribute('playsinline', ''); v.loop = true;
    box.parentNode.replaceChild(v, box);
    function say(s) { if (s === state) return; state = s; o.events.onStateChange({ data: s, target: self }); }
    function load(name, at) {
      var vp9 = name.indexOf('h264') < 0, type = vp9 ? 'video/webm; codecs="vp09.00.30.08, opus"' : 'video/mp4; codecs="avc1.64001e, mp4a.40.2"';
      console.log('STANDIN load ' + name + ' supported ' + MediaSource.isTypeSupported(type));
      say(-1); say(3);
      fetch(base + (vp9 ? 'clip-vp9.webm' : 'clip-h264.mp4')).then(function (r) { return r.arrayBuffer(); }).then(function (data) {
        var ms = new MediaSource(), n = 0, piece = 65536;
        v.src = URL.createObjectURL(ms);
        ms.addEventListener('sourceopen', function () {
          var sb = ms.addSourceBuffer(type);
          function more() { if (n >= data.byteLength) { ms.endOfStream(); return; } sb.appendBuffer(data.slice(n, n + piece)); n += piece; }
          sb.addEventListener('updateend', more); more();
          v.currentTime = at || 0;
          var p = v.play(); if (p) p.catch(function (e) { console.log('STANDIN refused ' + e.name); if (o.events.onAutoplayBlocked) o.events.onAutoplayBlocked({}); });
        });
      }).catch(function (e) { console.log('STANDIN failed ' + e); o.events.onError({ data: 5 }); });
    }
    v.addEventListener('playing', function () { say(1); });
    v.addEventListener('pause', function () { say(2); });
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
