// Sonicwave Web's sound: the browser's Web Audio, steered by the app (web/WebEngine.kt).
//
// Two players (A and B), each an <audio> element feeding its own chain: the Automix effects (the bass cut, the
// high-pass sweep, the echo), then its song level (volume leveling and the blend's fade). Both go into the master
// chain: headphone correction and the EQ (the same bands, frequencies and Q as the PC app, with the bass shelf at
// 105 Hz and the treble shelf at 7.5 kHz), the clipping guard, balance, stereo width and mono, the duck under the
// DJ's voice, the volume and a limiter. Blends are scheduled on the audio clock with the shared Automix curves, so
// they're exactly timed and click-free. Filters run on the browser's audio thread: a busy page never stutters them.
(function () {
  'use strict';

  var ctx = null;
  var players = [];
  var master = null;
  var cb = { ended: null, error: null, command: null };
  var blendTimer = null;
  var blendEnd = 0;
  var voiceSource = null;
  var dj = null;

  function now() { return ctx ? ctx.currentTime : 0; }

  function ensure() {
    if (ctx) return ctx;
    var AC = window.AudioContext || window.webkitAudioContext;
    ctx = new AC({ latencyHint: 'playback' });
    buildMaster();
    for (var i = 0; i < 2; i++) players.push(makePlayer(i));
    // A browser only lets sound start after a tap: resume whenever the page is used.
    var wake = function () { if (ctx.state !== 'running') ctx.resume().catch(function () {}); };
    ['pointerdown', 'keydown', 'touchend'].forEach(function (e) { window.addEventListener(e, wake, true); });
    return ctx;
  }

  // ------------------------------------------------------------------ the master chain

  function buildMaster() {
    var m = {};
    m.input = ctx.createGain();            // both players sum here
    m.pre = ctx.createGain();              // preamp, clipping guard
    m.filters = [];                        // correction + EQ + shelves (rebuilt when the count changes)
    m.filterOut = ctx.createGain();
    m.split = ctx.createChannelSplitter(2);
    m.merge = ctx.createChannelMerger(2);
    // Stereo stage as a 2x2 matrix: L' = ll*L + rl*R, R' = lr*L + rr*R (balance, width, mono).
    m.ll = ctx.createGain(); m.rl = ctx.createGain(); m.lr = ctx.createGain(); m.rr = ctx.createGain();
    m.duck = ctx.createGain();
    m.volume = ctx.createGain();
    m.limiter = ctx.createDynamicsCompressor();
    m.limiter.threshold.value = -1.0;
    m.limiter.knee.value = 0;
    m.limiter.ratio.value = 20;
    m.limiter.attack.value = 0.002;
    m.limiter.release.value = 0.06;
    m.analyser = ctx.createAnalyser();
    m.analyser.fftSize = 2048;
    m.analyser.smoothingTimeConstant = 0.6;

    m.input.connect(m.pre);
    m.pre.connect(m.filterOut);
    m.filterOut.connect(m.split);
    m.split.connect(m.ll, 0); m.split.connect(m.lr, 0);
    m.split.connect(m.rl, 1); m.split.connect(m.rr, 1);
    m.ll.connect(m.merge, 0, 0); m.rl.connect(m.merge, 0, 0);
    m.lr.connect(m.merge, 0, 1); m.rr.connect(m.merge, 0, 1);
    m.ll.gain.value = 1; m.rl.gain.value = 0; m.lr.gain.value = 0; m.rr.gain.value = 1;
    m.merge.connect(m.duck);
    m.duck.connect(m.volume);
    m.volume.connect(m.limiter);
    m.limiter.connect(m.analyser);
    m.analyser.connect(ctx.destination);
    master = m;
  }

  /** The EQ chain: [type, freq, q, gainDb] per filter (types: 0 peaking, 1 lowshelf, 2 highshelf). */
  function setFilters(list) {
    var m = master;
    var types = ['peaking', 'lowshelf', 'highshelf'];
    var t = now();
    if (list.length !== m.filters.length) {
      // A different number of filters: rewire (rare: a different band count or correction).
      m.pre.disconnect();
      m.filters.forEach(function (f) { f.disconnect(); });
      m.filters = list.map(function () { return ctx.createBiquadFilter(); });
      var prev = m.pre;
      m.filters.forEach(function (f) { prev.connect(f); prev = f; });
      prev.connect(m.filterOut);
      t = 0;
    }
    list.forEach(function (d, i) {
      var f = m.filters[i];
      f.type = types[d[0]] || 'peaking';
      var nyq = ctx.sampleRate * 0.45;
      var freq = Math.min(Math.max(d[1], 10), nyq);
      if (t === 0) {
        f.frequency.value = freq; f.Q.value = d[2]; f.gain.value = d[3];
      } else {
        // Glided, so moving a slider never clicks.
        f.frequency.setTargetAtTime(freq, t, 0.02);
        f.Q.setTargetAtTime(d[2], t, 0.02);
        f.gain.setTargetAtTime(d[3], t, 0.02);
      }
    });
  }

  function glide(param, v, sec) {
    var t = now();
    param.cancelScheduledValues(t);
    param.setValueAtTime(param.value, t);
    param.setTargetAtTime(v, t, sec || 0.03);
  }

  // ------------------------------------------------------------------ the players

  function makePlayer(i) {
    var p = { index: i };
    var a = new Audio();
    a.preload = 'auto';
    a.crossOrigin = 'anonymous';
    a.preservesPitch = true;
    p.el = a;
    p.src = ctx.createMediaElementSource(a);
    // The Automix effects: the bass cut (bass swap), the high-pass (filter sweep) and the echo (echo out).
    p.lowCut = ctx.createBiquadFilter();
    p.lowCut.type = 'lowshelf';
    p.lowCut.frequency.value = 180;
    p.lowCut.gain.value = 0;
    p.hp = ctx.createBiquadFilter();
    p.hp.type = 'highpass';
    p.hp.frequency.value = 10;
    p.hp.Q.value = 0.7071;
    p.dry = ctx.createGain();
    p.send = ctx.createGain();
    p.send.gain.value = 0;
    p.delay = ctx.createDelay(4.0);
    p.delay.delayTime.value = 0.25;
    p.feedback = ctx.createGain();
    p.feedback.gain.value = 0.55;
    p.level = ctx.createGain();   // volume leveling
    p.fade = ctx.createGain();    // the blend's fade (1 when not blending)
    p.src.connect(p.lowCut);
    p.lowCut.connect(p.hp);
    p.hp.connect(p.dry);
    p.hp.connect(p.send);
    p.send.connect(p.delay);
    p.delay.connect(p.feedback);
    p.feedback.connect(p.delay);
    p.dry.connect(p.level);
    p.delay.connect(p.level);
    p.level.connect(p.fade);
    p.fade.connect(master.input);
    a.addEventListener('ended', function () { if (cb.ended) cb.ended(i); });
    // Once a song is really playing (its start has loaded), it's downloaded whole in the background (see wholeSongs).
    a.addEventListener('playing', function () { if (p.url) { playingUrl = p.url; planWhole(); } });
    a.addEventListener('error', function () {
      if (!a.getAttribute('src')) return;
      var e = a.error;
      var why = !e ? 'unknown error' : ({ 1: 'stopped', 2: 'network error', 3: "couldn't decode it", 4: "this browser can't play this file" }[e.code] || ('error ' + e.code));
      if (cb.error) cb.error(i, why);
    });
    return p;
  }

  function resetFx(p) {
    var t = now();
    [p.lowCut.gain, p.hp.frequency, p.send.gain, p.dry.gain, p.fade.gain].forEach(function (g) { g.cancelScheduledValues(t); });
    p.lowCut.gain.setValueAtTime(0, t);
    p.hp.frequency.setValueAtTime(10, t);
    p.send.gain.setValueAtTime(0, t);
    p.dry.gain.setValueAtTime(1, t);
    p.fade.gain.setValueAtTime(1, t);
  }

  function play(i) {
    ensure();
    if (ctx.state !== 'running') ctx.resume().catch(function () {});
    var r = players[i].el.play();
    if (r) r.catch(function () {});
  }

  // ------------------------------------------------------------------ blends

  /**
   * A blend from player [from] into [to], [startIn] seconds from now, lasting [dur]: [curves] are the shared Automix
   * curves sampled evenly (inVol, outVol, inLowCut, outLowCut, outHpHz, outEchoSend, outDry). The new song starts at
   * [toStart] seconds at [rate] (its tempo matched to the old one's), then eases back to its own tempo over 8 s.
   */
  function blend(from, to, startIn, dur, curves, toStart, rate, echoSec) {
    ensure();
    var a = players[from], b = players[to];
    var t0 = now() + Math.max(0.02, startIn);
    var f = function (arr) { return new Float32Array(arr); };
    var setCurve = function (param, arr, mapper) {
      var v = arr.map(mapper);
      var t = now();
      // From the value now to where the curve starts, then the curve (Web Audio won't let them overlap).
      param.cancelScheduledValues(t);
      param.setValueAtTime(v[0], t);
      param.setValueCurveAtTime(f(v), t0, Math.max(0.05, dur));
    };
    a.delay.delayTime.setValueAtTime(Math.min(Math.max(echoSec, 0.02), 3.9), now());
    setCurve(b.fade.gain, curves.inVol, function (x) { return x; });
    setCurve(a.fade.gain, curves.outVol, function (x) { return x; });
    setCurve(b.lowCut.gain, curves.inLowCut, function (x) { return -30 * x; });
    setCurve(a.lowCut.gain, curves.outLowCut, function (x) { return -30 * x; });
    setCurve(a.hp.frequency, curves.outHpHz, function (x) { return x > 1 ? x : 10; });
    setCurve(a.send.gain, curves.outEchoSend, function (x) { return x; });
    setCurve(a.dry.gain, curves.outDry, function (x) { return x; });
    // Start the new song just as the blend begins (a little early: the element takes a moment to start).
    var el = b.el;
    var startLater = Math.max(0, (t0 - now()) * 1000 - 120);
    clearTimeout(blendTimer);
    blendTimer = setTimeout(function () {
      try { el.currentTime = Math.max(0, toStart - 0.12 * rate); } catch (e) {}
      el.playbackRate = rate;
      play(to);
      // Back to the song's own tempo once the blend is done, over eight seconds.
      if (Math.abs(rate - 1) > 1e-4) {
        var steps = 40, k = 0;
        setTimeout(function step() {
          k++;
          el.playbackRate = rate + (1 - rate) * (k / steps);
          if (k < steps) setTimeout(step, 200);
        }, Math.max(0, dur * 1000));
      }
    }, startLater);
    blendEnd = t0 + dur;
  }

  function endBlend(from, to) {
    clearTimeout(blendTimer);
    blendEnd = 0;
    if (from >= 0) { players[from].el.pause(); resetFx(players[from]); }
    if (to >= 0) resetFx(players[to]);
  }

  // ------------------------------------------------------------------ the DJ's voice

  function voice(pcm16, rate, onStart, onDone) {
    ensure();
    stopVoice();
    var frames = (pcm16.length / 2) | 0;
    var buf = ctx.createBuffer(2, Math.max(1, frames), rate);
    var l = buf.getChannelData(0), r = buf.getChannelData(1);
    for (var i = 0; i < frames; i++) {
      l[i] = ((pcm16.charCodeAt(i * 2) << 16) >> 16) / 32768;
      r[i] = ((pcm16.charCodeAt(i * 2 + 1) << 16) >> 16) / 32768;
    }
    var s = ctx.createBufferSource();
    s.buffer = buf;
    s.connect(master.volume);
    s.onended = function () { if (voiceSource === s) { voiceSource = null; onDone(); } };
    voiceSource = s;
    s.start();
    onStart();
  }

  function stopVoice() {
    if (voiceSource) { var s = voiceSource; voiceSource = null; try { s.stop(); } catch (e) {} }
  }

  // ------------------------------------------------------------------ the DJ Deck's output

  /**
   * The DJ Deck mixes in the app; this asks it for each next block ([pull] returns 16-bit stereo samples as
   * characters) and plays them, with a few blocks of headroom so a busy page doesn't make it stutter.
   */
  function djStart(pull) {
    ensure();
    if (dj) return ctx.sampleRate;
    var node = ctx.createScriptProcessor(2048, 0, 2);
    node.onaudioprocess = function (e) {
      var n = e.outputBuffer.length;
      var s = pull(n);
      var l = e.outputBuffer.getChannelData(0), r = e.outputBuffer.getChannelData(1);
      for (var i = 0; i < n; i++) {
        l[i] = s.length > i * 2 ? ((s.charCodeAt(i * 2) << 16) >> 16) / 32768 : 0;
        r[i] = s.length > i * 2 + 1 ? ((s.charCodeAt(i * 2 + 1) << 16) >> 16) / 32768 : 0;
      }
    };
    node.connect(master.volume);
    dj = node;
    if (ctx.state !== 'running') ctx.resume().catch(function () {});
    return ctx.sampleRate;
  }

  function djStop() {
    if (!dj) return;
    dj.onaudioprocess = null;
    try { dj.disconnect(); } catch (e) {}
    dj = null;
  }

  /** Downloads and decodes a whole song for a deck; [chunk] gets 16-bit stereo characters, a second at a time. */
  function decode(url, onBegin, onChunk, onDone) {
    ensure();
    fetch(url).then(function (r) {
      if (!r.ok) throw new Error('HTTP ' + r.status);
      return r.arrayBuffer();
    }).then(function (data) {
      return ctx.decodeAudioData(data);
    }).then(function (audio) {
      var rate = audio.sampleRate;
      onBegin(rate, Math.round(audio.duration * 1000));
      var l = audio.getChannelData(0);
      var r = audio.numberOfChannels > 1 ? audio.getChannelData(1) : l;
      var n = audio.length;
      var step = rate;
      var at = 0;
      var next = function () {
        var end = Math.min(n, at + step);
        var parts = [];
        for (var i = at; i < end; i++) {
          var a = Math.max(-1, Math.min(1, l[i])), b = Math.max(-1, Math.min(1, r[i]));
          parts.push(String.fromCharCode((a * 32767) & 0xFFFF, (b * 32767) & 0xFFFF));
        }
        var more = onChunk(parts.join(''), end - at);
        at = end;
        if (at < n && more) setTimeout(next, 0); else onDone(true);
      };
      next();
    }).catch(function () { onDone(false); });
  }

  // ------------------------------------------------------------------ whole songs, kept ready
  //
  // A player streams its song, and a seek to a part that isn't loaded yet asks the server again, a few times while it
  // finds the spot: through a far-away proxy that took seconds on a phone. Like the phone app saving songs ahead, the
  // song playing is downloaded whole in the background (once it has started), then the next one, one at a time. A
  // seek in a downloaded song is instant (the player moves to the downloaded copy), and a song that's already here
  // plays from it.
  var WHOLE_KEEP = 3;
  var WHOLE_MAX_BYTES = 200 * 1024 * 1024;
  var whole = {};        // url -> { blob: object URL once downloaded, done }
  var wholeOrder = [];   // urls, oldest first
  var wholeBusy = null;  // { url, entry, ctrl } of the download running
  var playingUrl = null; // the song that started playing last
  var nextUrl = null;    // the song after it (prefetch)

  function wholeInUse(u) { return u === playingUrl || u === nextUrl || players.some(function (p) { return p.url === u; }); }

  function dropWhole(u) {
    var e = whole[u];
    if (!e) return;
    delete whole[u];
    wholeOrder = wholeOrder.filter(function (x) { return x !== u; });
    if (wholeBusy && wholeBusy.url === u) {
      try { if (wholeBusy.ctrl) wholeBusy.ctrl.abort(); } catch (x) {}
      wholeBusy = null;
    }
    if (e.blob) URL.revokeObjectURL(e.blob);
  }

  /** Keeps the downloads to the song playing and the next one (in that order), and the newest few done. */
  function planWhole() {
    if (!window.fetch || !window.URL || !URL.createObjectURL) return;
    if (navigator.connection && navigator.connection.saveData) return;
    // Nothing until music plays: opening the app (its last song ready, paused) downloads nothing.
    if (!playingUrl) return;
    var want = [];
    if (playingUrl) want.push(playingUrl);
    if (nextUrl && nextUrl !== playingUrl) want.push(nextUrl);
    // A download that's no longer wanted, or the next song's while the one playing isn't here yet, stops.
    if (wholeBusy) {
      var first = want[0] && !(whole[want[0]] && whole[want[0]].done) ? want[0] : null;
      if (want.indexOf(wholeBusy.url) < 0 || (first && wholeBusy.url !== first)) dropWhole(wholeBusy.url);
    }
    want.forEach(function (u) { if (!whole[u]) { whole[u] = { blob: null, done: false }; wholeOrder.push(u); } });
    // Forget the oldest finished ones no player needs.
    var extra = wholeOrder.filter(function (u) { return whole[u] && whole[u].done && !wholeInUse(u); });
    var keep = wholeOrder.filter(function (u) { return whole[u] && whole[u].done; }).length;
    while (keep > WHOLE_KEEP && extra.length) { dropWhole(extra.shift()); keep--; }
    // Unfinished ones nobody wants any more go too.
    wholeOrder.slice().forEach(function (u) { if (whole[u] && !whole[u].done && want.indexOf(u) < 0) dropWhole(u); });
    if (wholeBusy) return;
    var u = null;
    for (var k = 0; k < want.length; k++) if (whole[want[k]] && !whole[want[k]].done) { u = want[k]; break; }
    if (u) downloadWhole(u);
  }

  function downloadWhole(u) {
    var e = whole[u];
    var ctrl = window.AbortController ? new AbortController() : null;
    var job = { url: u, entry: e, ctrl: ctrl };
    wholeBusy = job;
    var t0 = performance.now();
    fetch(u, ctrl ? { signal: ctrl.signal } : {}).then(function (r) {
      if (!r.ok) throw new Error('HTTP ' + r.status);
      var len = +(r.headers.get('content-length') || 0);
      if (len > WHOLE_MAX_BYTES) throw new Error('too big');
      return r.blob();
    }).then(function (b) {
      if (whole[u] !== e) return;
      e.blob = URL.createObjectURL(b);
      e.done = true;
      console.log('Sonicwave: song downloaded whole (' + (b.size / 1e6).toFixed(1) + ' MB in ' + Math.round(performance.now() - t0) +
        ' ms): seeking in it is instant');
    }).catch(function () {
      // Not possible (too big, another site that doesn't allow it, offline): it just streams, as before.
      if (whole[u] === e) { delete whole[u]; wholeOrder = wholeOrder.filter(function (x) { return x !== u; }); }
    }).then(function () {
      if (wholeBusy === job) { wholeBusy = null; planWhole(); }
    });
  }

  /** Moves player [i] to its downloaded copy at [sec] (a seek to a part the stream hasn't loaded). */
  function moveToWhole(p, sec, done) {
    var el = p.el, e = whole[p.url];
    var wasPlaying = !el.paused, rate = el.playbackRate;
    p.pendingSeek = sec;
    el.src = e.blob;
    el.addEventListener('loadedmetadata', function () {
      try { el.currentTime = sec; } catch (x) {}
      p.pendingSeek = null;
      el.playbackRate = rate;
      el.preservesPitch = true;
      if (wasPlaying) el.play().catch(function () {});
      else done('ready');
    }, { once: true });
    el.load();
  }

  // ------------------------------------------------------------------ what the app calls

  globalThis.SwAudio = {
    init: function (onEnded, onError, onCommand) {
      cb.ended = onEnded; cb.error = onError; cb.command = onCommand;
      if ('mediaSession' in navigator) {
        var ms = navigator.mediaSession;
        var on = function (action, fn) { try { ms.setActionHandler(action, fn); } catch (e) {} };
        on('play', function () { onCommand('play'); });
        on('pause', function () { onCommand('pause'); });
        on('nexttrack', function () { onCommand('next'); });
        on('previoustrack', function () { onCommand('previous'); });
        on('seekto', function (d) { if (d && d.seekTime != null) onCommand('seek:' + Math.round(d.seekTime * 1000)); });
      }
    },
    load: function (i, url, startSec) {
      ensure();
      var p = players[i];
      resetFx(p);
      p.url = url;
      p.pendingSeek = null;
      var e = whole[url];
      p.el.src = e && e.done ? e.blob : url;
      if (startSec > 0) p.el.addEventListener('loadedmetadata', function () { try { p.el.currentTime = startSec; } catch (e) {} }, { once: true });
      p.el.load();
    },
    play: play,
    /** The song after the one playing ([url], or null for none): it's downloaded whole after the one playing. */
    prefetch: function (url) { nextUrl = url || null; planWhole(); },
    /** For looking into from the browser's console: the players and the downloaded songs. */
    inspect: function () { return { players: players, whole: whole, playing: playingUrl, next: nextUrl, busy: wholeBusy && wholeBusy.url }; },
    pause: function (i) { if (players[i]) players[i].el.pause(); },
    stop: function (i) {
      var p = players[i];
      if (!p) return;
      p.url = null;
      p.pendingSeek = null;
      p.el.pause();
      p.el.removeAttribute('src');
      p.el.load();
      resetFx(p);
    },
    seek: function (i, sec) {
      var p = players[i];
      if (!p) return;
      // How long a seek takes until the music plays again (printed, to see what's slow on a phone).
      var t = performance.now(), el = p.el, from = el.currentTime;
      var buffered = false;
      try { for (var b = 0; b < el.buffered.length; b++) if (sec >= el.buffered.start(b) && sec <= el.buffered.end(b)) buffered = true; } catch (e) {}
      var w = p.url ? whole[p.url] : null;
      var move = !buffered && w && w.done && el.getAttribute('src') !== w.blob;
      var how = buffered ? '(already loaded)' : move ? '(from the downloaded copy)' : el.getAttribute('src') && w && el.getAttribute('src') === w.blob ? '(downloaded)' : '(not loaded yet)';
      var finished = false;
      var done = function (what) {
        if (finished) return;
        finished = true;
        el.removeEventListener('seeked', onSeeked);
        el.removeEventListener('playing', onPlaying);
        console.log('Sonicwave: seek from ' + Math.round(from) + ' s to ' + Math.round(sec) + ' s ' + how +
          ' took ' + Math.round(performance.now() - t) + ' ms until ' + what);
      };
      var onSeeked = function () { if (el.paused) done('ready'); };
      var onPlaying = function () { done('playing'); };
      el.addEventListener('seeked', onSeeked);
      el.addEventListener('playing', onPlaying);
      if (move) { moveToWhole(p, sec, done); return; }
      try { el.currentTime = sec; } catch (e) {}
    },
    time: function (i) { var p = players[i]; return !p ? 0 : p.pendingSeek != null ? p.pendingSeek : p.el.currentTime; },
    duration: function (i) { var d = players[i] ? players[i].el.duration : 0; return isFinite(d) ? d : 0; },
    paused: function (i) { return players[i] ? players[i].el.paused : true; },
    hasSource: function (i) { return !!(players[i] && players[i].el.getAttribute('src')); },
    setRate: function (i, r) { if (players[i]) { players[i].el.playbackRate = r; players[i].el.preservesPitch = true; } },
    setLevel: function (i, linear) { ensure(); glide(players[i].level.gain, linear, 0.05); },
    setVolume: function (v) { ensure(); glide(master.volume.gain, v, 0.03); },
    setDuck: function (v) { ensure(); glide(master.duck.gain, v, 0.25); },
    /** The EQ and the stereo stage: [filters] as for setFilters, the gain before them, and the 2x2 stereo matrix. */
    setSound: function (filters, preDb, ll, rl, lr, rr) {
      ensure();
      setFilters(filters);
      glide(master.pre.gain, Math.pow(10, preDb / 20), 0.03);
      glide(master.ll.gain, ll); glide(master.rl.gain, rl); glide(master.lr.gain, lr); glide(master.rr.gain, rr);
    },
    blend: blend,
    endBlend: endBlend,
    blending: function () { return ctx != null && blendEnd > now(); },
    voice: voice,
    stopVoice: stopVoice,
    pauseVoice: function () { if (ctx) ctx.suspend().catch(function () {}); },
    resumeVoice: function () { if (ctx) ctx.resume().catch(function () {}); },
    /** [n] levels 0..255 from low to high, as characters, for the visualizer. */
    spectrum: function (n) {
      if (!master) return '';
      var bins = new Uint8Array(master.analyser.frequencyBinCount);
      master.analyser.getByteFrequencyData(bins);
      var out = [];
      var nyq = ctx.sampleRate / 2;
      for (var k = 0; k < n; k++) {
        // Bands spaced evenly in pitch, 30 Hz to 16 kHz.
        var lo = 30 * Math.pow(16000 / 30, k / n), hi = 30 * Math.pow(16000 / 30, (k + 1) / n);
        var a = Math.floor(lo / nyq * bins.length), b = Math.max(a + 1, Math.ceil(hi / nyq * bins.length));
        var m = 0;
        for (var j = a; j < b && j < bins.length; j++) if (bins[j] > m) m = bins[j];
        out.push(String.fromCharCode(m));
      }
      return out.join('');
    },
    sampleRate: function () { ensure(); return ctx.sampleRate; },
    djStart: djStart,
    djStop: djStop,
    decode: decode,
  };
})();
