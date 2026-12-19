/*
 * Copyright 2026 Nika contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 */
package com.google.android.accessibility.talkback.ask

/**
 * Nika: the hidden page of GPT-Live. Android has WebRTC only inside WebView, so the page takes the microphone and the
 * camera, makes the WebRTC offer and plays the voice. The OpenAI key never reaches the page: Nika sends the offer to OpenAI
 * itself and gives the page only the answer.
 *
 * Page -> Nika: nika.post(JSON with "type" and "attempt").
 * Nika -> page: gpt.start(options), gpt.answer(sdp), gpt.halt(), gpt.stop(), gpt.mic(on), gpt.camera(on), gpt.flip(), gpt.hush().
 */
internal object NikaGptPage {
  const val BASE_URL = "https://nika-gpt.invalid/"

  const val HTML =
    """<!DOCTYPE html>
<html><head><meta charset="utf-8"></head>
<body><audio id="voice" autoplay playsinline></audio>
<script>
'use strict';
(function () {
  var voice = document.getElementById('voice');
  var pc = null, events = null, mic = null, cam = null, video = null, receiver = null;
  var opts = {}, gen = 0, camTurn = 0, facing = 'environment', camWanted = false;
  var hushed = false, hushedAt = 0, saidAt = 0, loudAt = 0;

  function post(type, data) {
    var m = data || {};
    m.type = type;
    m.attempt = opts.attempt || 0;
    try { nika.post(JSON.stringify(m)); } catch (e) {}
  }
  function why(e) { return e && e.name ? e.name + (e.message ? ': ' + e.message : '') : String(e); }

  function codecs(kind) { try { var c = kind.getCapabilities('video'); return c ? c.codecs : []; } catch (e) { return []; } }
  function h264(c) { return /h264/i.test(c.mimeType); }
  function preferH264(t) {
    if (!t.setCodecPreferences) return;
    var lists = [codecs(RTCRtpSender), codecs(RTCRtpReceiver)];
    for (var i = 0; i < lists.length; i++) {
      var good = lists[i].filter(h264);
      if (!good.length) continue;
      try { t.setCodecPreferences(good.concat(lists[i].filter(function (c) { return !h264(c); }))); return; } catch (e) {}
    }
  }

  function stopCam() { if (cam) { cam.onended = null; cam.stop(); cam = null; } }
  async function startCam() {
    var turn = ++camTurn;
    stopCam();
    if (!video) return;
    var fps = opts.fps || 10;
    function wanted(exact) {
      return { audio: false, video: { facingMode: exact ? { exact: facing } : facing,
        width: { ideal: opts.width || 1280 }, height: { ideal: opts.height || 720 }, frameRate: { ideal: fps, max: fps } } };
    }
    try {
      var s;
      try { s = await navigator.mediaDevices.getUserMedia(wanted(true)); }
      catch (e) { if (e.name !== 'OverconstrainedError') throw e; s = await navigator.mediaDevices.getUserMedia(wanted(false)); }
      var track = s.getVideoTracks()[0];
      if (turn !== camTurn || !camWanted || !video) { track.stop(); return; }
      track.contentHint = 'detail';
      track.onended = function () { if (cam === track) { cam = null; post('camera', { on: false, facing: facing, error: 'ended' }); } };
      cam = track;
      await video.sender.replaceTrack(track);
      post('camera', { on: true, facing: facing });
    } catch (e) {
      if (turn === camTurn) post('camera', { on: false, facing: facing, error: why(e) });
    }
  }
  function camOff() {
    camTurn++;
    stopCam();
    if (video) video.sender.replaceTrack(null).catch(function () {});
    post('camera', { on: false, facing: facing });
  }

  function gathered(p, ms) {
    return new Promise(function (ok) {
      if (p.iceGatheringState === 'complete') return ok();
      var timer = setTimeout(done, ms);
      function check() { if (p.iceGatheringState === 'complete') done(); }
      function done() { clearTimeout(timer); p.removeEventListener('icegatheringstatechange', check); ok(); }
      p.addEventListener('icegatheringstatechange', check);
    });
  }

  function close() {
    camTurn++;
    stopCam();
    var p = pc;
    pc = null; events = null; video = null; receiver = null;
    voice.srcObject = null; hushed = false; voice.muted = false;
    if (p) { try { p.close(); } catch (e) {} }
  }

  function onEvent(text) {
    var e;
    try { e = JSON.parse(text); } catch (x) { return; }
    var s = e.session || {};
    switch (e.type) {
      case 'session.started': post('started', { id: s.id || '' }); break;
      case 'session.input_transcript.delta': post('heard', { text: e.delta || '' }); break;
      case 'session.output_transcript.delta': saidAt = Date.now(); post('said', { text: e.delta || '' }); break;
      case 'session.closed': post('closed', { reason: e.reason || s.reason || '' }); break;
      case 'error': var r = e.error || {}; post('error', { code: r.code || '', message: r.message || '' }); break;
    }
  }

  async function start(o) {
    var my = ++gen;
    close();
    opts = o || {};
    facing = opts.front ? 'user' : 'environment';
    camWanted = !!opts.camera;
    if (!mic || mic.readyState !== 'live') {
      try {
        var st = await navigator.mediaDevices.getUserMedia({ audio: { echoCancellation: true, noiseSuppression: true, autoGainControl: true }, video: false });
        mic = st.getAudioTracks()[0];
      } catch (e) { post('mic.error', { error: why(e) }); return; }
      if (my !== gen) return;
    }
    mic.enabled = opts.micOn !== false;
    var p = new RTCPeerConnection();
    pc = p;
    p.addTrack(mic, new MediaStream([mic]));
    video = p.addTransceiver('video', { direction: 'sendonly' });
    preferH264(video);
    var ch = p.createDataChannel('oai-events');
    events = ch;
    ch.onopen = function () { if (p === pc) post('channel', { open: true }); };
    ch.onclose = function () { if (p === pc) post('channel', { open: false }); };
    ch.onmessage = function (e) { if (p === pc) onEvent(e.data); };
    p.ontrack = function (e) {
      if (p !== pc || e.track.kind !== 'audio') return;
      receiver = e.receiver;
      voice.srcObject = (e.streams && e.streams[0]) || new MediaStream([e.track]);
      voice.play().catch(function () {});
    };
    p.onconnectionstatechange = function () { if (p === pc) post('connection', { state: p.connectionState }); };
    var offer = await p.createOffer();
    await p.setLocalDescription(offer);
    await gathered(p, 3000);
    if (my !== gen) return;
    post('offer', { sdp: p.localDescription.sdp });
    if (camWanted) startCam();
  }

  async function answer(sdp) {
    var p = pc;
    if (!p) return;
    await p.setRemoteDescription({ type: 'answer', sdp: sdp });
    var at = sdp.search(/^m=video /m);
    var part = at < 0 ? '' : sdp.slice(at).split(/\r?\nm=/)[0];
    if (!part || /^m=video 0 /.test(part) || /a=inactive/.test(part)) post('video.rejected', {});
  }

  // "Interrupt": the voice is muted until GPT has been quiet for a moment.
  setInterval(function () {
    if (!hushed) return;
    var now = Date.now(), level = -1;
    try { var src = receiver ? receiver.getSynchronizationSources() : []; if (src.length && typeof src[0].audioLevel === 'number') level = src[0].audioLevel; } catch (e) {}
    if (level > 0.01) loudAt = now;
    var talking = now - saidAt < 1500 || (level >= 0 && now - loudAt < 600);
    if ((!talking && now - hushedAt > 600) || now - hushedAt > 30000) { hushed = false; voice.muted = false; }
  }, 100);

  window.gpt = {
    start: function (o) { start(o).catch(function (e) { post('start.error', { error: why(e) }); }); },
    answer: function (sdp) { answer(sdp).catch(function (e) { post('answer.error', { error: why(e) }); }); },
    halt: function () { gen++; close(); },
    stop: function () {
      gen++;
      var ch = events;
      try { if (ch && ch.readyState === 'open') ch.send(JSON.stringify({ type: 'session.close' })); } catch (e) {}
      setTimeout(function () { close(); if (mic) { mic.stop(); mic = null; } post('stopped', {}); }, ch ? 300 : 0);
    },
    mic: function (on) { opts.micOn = on; if (mic) mic.enabled = on; },
    camera: function (on) { camWanted = on; if (on) startCam(); else camOff(); },
    flip: function () { facing = facing === 'user' ? 'environment' : 'user'; if (camWanted) startCam(); else post('camera', { on: false, facing: facing }); },
    hush: function () { if (!pc) return; hushed = true; hushedAt = Date.now(); voice.muted = true; }
  };

  post('ready', { webrtc: typeof RTCPeerConnection === 'function', media: !!(navigator.mediaDevices && navigator.mediaDevices.getUserMedia) });
})();
</script></body></html>"""
}
