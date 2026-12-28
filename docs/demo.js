(() => {
  'use strict';

  const canvas = document.getElementById('badge-canvas');
  const ctx = canvas.getContext('2d');
  const clockOverlay = document.getElementById('clock-overlay');
  const previewMeta = document.getElementById('preview-meta');

  const resSelect = document.getElementById('resolution-select');
  const toggleClock = document.getElementById('toggle-clock');
  const modeButtons = [...document.querySelectorAll('[role="tab"][data-mode]')];
  const panels = {
    pocketwatch: document.getElementById('panel-pocketwatch'),
    cyber: document.getElementById('panel-cyber'),
    photo: document.getElementById('panel-photo'),
    solid: document.getElementById('panel-solid')
  };

  // Controls
  const pwTheme = document.getElementById('pw-theme');
  const pwFps = document.getElementById('pw-fps');
  const pwFpsVal = document.getElementById('pw-fps-val');
  const pwHands = document.getElementById('pw-hands');

  const cyberTitle = document.getElementById('cyber-title');
  const cyberSubtitle = document.getElementById('cyber-subtitle');
  const cyberStyle = document.getElementById('cyber-style');
  const cyberAccent = document.getElementById('cyber-accent');
  const cyberSwatches = [...document.querySelectorAll('#cyber-swatches .swatch')];

  const photoFile = document.getElementById('photo-file');
  const photoZoom = document.getElementById('photo-zoom');
  const photoZoomVal = document.getElementById('photo-zoom-val');
  const photoPanX = document.getElementById('photo-pan-x');
  const photoPanY = document.getElementById('photo-pan-y');
  const photoPixelated = document.getElementById('photo-pixelated');

  const solidColor = document.getElementById('solid-color');

  // Protocol Inspector cells
  const hexTimeEl = document.getElementById('hex-time');
  const hexStartEl = document.getElementById('hex-start');

  // Export & Web Bluetooth buttons
  const btnDownloadJpg = document.getElementById('btn-download-jpg');
  const btnDownloadAvi = document.getElementById('btn-download-avi');
  const btnBleConnect = document.getElementById('btn-ble-connect');
  const bleStatus = document.getElementById('ble-status');
  const bleControls = document.getElementById('ble-controls');
  const bleStatName = document.getElementById('ble-stat-name');
  const bleStatBat = document.getElementById('ble-stat-bat');
  const bleStatStorage = document.getElementById('ble-stat-storage');
  const btnBleFind = document.getElementById('btn-ble-find');
  const btnBleTime = document.getElementById('btn-ble-time');
  const btnBlePush = document.getElementById('btn-ble-push');
  const bleProgress = document.getElementById('ble-progress');

  const state = {
    mode: 'pocketwatch',
    size: 240,
    phase: 0,
    fps: 8,
    photoImage: null,
    reducedMotion: window.matchMedia('(prefers-reduced-motion: reduce)').matches
  };

  // --- Utilities ---
  const toHex = (bytes) => Array.from(bytes, (b) => (b & 0xff).toString(16).padStart(2, '0')).join(' ');
  const u16be = (v) => [(v >>> 8) & 0xff, v & 0xff];
  const u32be = (v) => [(v >>> 24) & 0xff, (v >>> 16) & 0xff, (v >>> 8) & 0xff, v & 0xff];
  const readU16be = (b, o) => ((b[o] << 8) | b[o + 1]) >>> 0;
  const readU32be = (b, o) => (((b[o] << 24) | (b[o + 1] << 16) | (b[o + 2] << 8) | b[o + 3]) >>> 0);

  const buildProtocolFrame = (cmd, sub, payload = []) =>
    new Uint8Array([0xcd, ...u16be(5 + payload.length), cmd, 0x01, sub, ...u16be(payload.length), ...payload]);

  const buildSyncTimeFrame = (now = new Date()) => {
    const y = Math.max(0, Math.min(63, now.getFullYear() - 2000));
    const packed =
      ((y & 0x3f) << 26) |
      (((now.getMonth() + 1) & 0x0f) << 22) |
      ((now.getDate() & 0x1f) << 17) |
      ((now.getHours() & 0x1f) << 12) |
      ((now.getMinutes() & 0x3f) << 6) |
      (now.getSeconds() & 0x3f);
    return buildProtocolFrame(0x12, 0x01, u32be(packed));
  };

  const buildBg02StartFrame = (payloadLen, isAvi, token = 0x000015a2) =>
    buildProtocolFrame(0x1f, 0x02, [
      ...u32be(token),
      isAvi ? 0x01 : 0x02,
      0x08,
      0, 0, 0,
      ...u32be(payloadLen),
      0, 0, 0, 0
    ]);

  // --- Drawing Helpers ---
  function drawGear(g, cx, cy, outerR, teeth, angle, fill, stroke) {
    g.save();
    g.translate(cx, cy);
    g.rotate(angle);
    g.beginPath();
    const innerR = outerR * 0.78;
    const step = (Math.PI * 2) / teeth;
    for (let i = 0; i < teeth; i++) {
      const a0 = i * step;
      const a1 = a0 + step * 0.25;
      const a2 = a0 + step * 0.5;
      const a3 = a0 + step * 0.75;
      if (i === 0) g.moveTo(Math.cos(a0) * innerR, Math.sin(a0) * innerR);
      else g.lineTo(Math.cos(a0) * innerR, Math.sin(a0) * innerR);
      g.lineTo(Math.cos(a1) * outerR, Math.sin(a1) * outerR);
      g.lineTo(Math.cos(a2) * outerR, Math.sin(a2) * outerR);
      g.lineTo(Math.cos(a3) * innerR, Math.sin(a3) * innerR);
    }
    g.closePath();
    g.fillStyle = fill;
    g.fill();
    g.strokeStyle = stroke;
    g.lineWidth = Math.max(1, outerR * 0.05);
    g.stroke();

    // Inner hub cutout
    g.beginPath();
    g.arc(0, 0, outerR * 0.32, 0, Math.PI * 2);
    g.fillStyle = '#0c101a';
    g.fill();
    g.stroke();
    g.restore();
  }

  function renderPocketwatch(g, size, phase) {
    const cx = size / 2;
    const cy = size / 2;
    const r = size / 2;
    const palettes = {
      brass: { bg0: '#16110a', bg1: '#0a0806', metal: '#d4a653', metalDark: '#8b6528', accent: '#f6d58e', tick: '#e8c47a' },
      silver: { bg0: '#121826', bg1: '#070a12', metal: '#cbd5e1', metalDark: '#64748b', accent: '#38bdf8', tick: '#e2e8f0' },
      copper: { bg0: '#170f0d', bg1: '#090707', metal: '#d97757', metalDark: '#7c3f2c', accent: '#34d399', tick: '#f5b89a' }
    };
    const pal = palettes[pwTheme.value] || palettes.brass;

    // Background radial dial
    const bg = g.createRadialGradient(cx, cy, r * 0.1, cx, cy, r);
    bg.addColorStop(0, pal.bg0);
    bg.addColorStop(1, pal.bg1);
    g.fillStyle = bg;
    g.fillRect(0, 0, size, size);

    // Interlocking rotating gears
    const rad = phase * Math.PI * 2;
    drawGear(g, cx - r * 0.24, cy + r * 0.14, r * 0.34, 12, rad, pal.metalDark, pal.metal);
    drawGear(g, cx + r * 0.28, cy + r * 0.18, r * 0.24, 9, -rad * (12 / 9) + 0.3, pal.metalDark, pal.accent);
    drawGear(g, cx + r * 0.04, cy - r * 0.24, r * 0.22, 10, -rad * (12 / 10), '#241c13', pal.metal);

    // Outer engraved bezel ring
    g.strokeStyle = pal.metal;
    g.lineWidth = size * 0.032;
    g.beginPath();
    g.arc(cx, cy, r - size * 0.025, 0, Math.PI * 2);
    g.stroke();

    // Hour tick marks & roman accents
    for (let i = 0; i < 60; i++) {
      const a = (i / 60) * Math.PI * 2 - Math.PI / 2;
      const isHour = i % 5 === 0;
      const r0 = r - size * (isHour ? 0.11 : 0.075);
      const r1 = r - size * 0.048;
      g.strokeStyle = isHour ? pal.accent : pal.metalDark;
      g.lineWidth = isHour ? size * 0.012 : size * 0.005;
      g.beginPath();
      g.moveTo(cx + Math.cos(a) * r0, cy + Math.sin(a) * r0);
      g.lineTo(cx + Math.cos(a) * r1, cy + Math.sin(a) * r1);
      g.stroke();
    }

    // Analog hands (local time)
    if (pwHands.checked) {
      const now = new Date();
      const sec = now.getSeconds() + phase;
      const min = now.getMinutes() + sec / 60;
      const hr = (now.getHours() % 12) + min / 60;

      const drawHand = (angle, length, width, color) => {
        g.save();
        g.translate(cx, cy);
        g.rotate(angle - Math.PI / 2);
        g.strokeStyle = color;
        g.lineWidth = width;
        g.lineCap = 'round';
        g.beginPath();
        g.moveTo(-length * 0.18, 0);
        g.lineTo(length, 0);
        g.stroke();
        g.restore();
      };

      drawHand((hr / 12) * Math.PI * 2, r * 0.48, size * 0.026, pal.accent);
      drawHand((min / 60) * Math.PI * 2, r * 0.70, size * 0.018, '#ffffff');
      drawHand((sec / 60) * Math.PI * 2, r * 0.78, size * 0.008, '#fb7185');

      // Center jewel cap
      g.fillStyle = pal.accent;
      g.beginPath();
      g.arc(cx, cy, size * 0.032, 0, Math.PI * 2);
      g.fill();
    }
  }

  function renderCyber(g, size, phase) {
    const cx = size / 2;
    const cy = size / 2;
    const r = size / 2;
    const accent = cyberAccent.value || '#38bdf8';
    const style = cyberStyle.value;
    const pulse = 0.5 + 0.5 * Math.sin(phase * Math.PI * 2);

    const grad = g.createLinearGradient(0, 0, size, size);
    grad.addColorStop(0, '#080c16');
    grad.addColorStop(0.5, '#111a2e');
    grad.addColorStop(1, '#080c16');
    g.fillStyle = grad;
    g.fillRect(0, 0, size, size);

    if (style === 'neon' || style === 'static') {
      g.save();
      g.translate(cx, cy);
      if (style === 'neon') g.rotate(phase * Math.PI * 2);
      const ring = g.createLinearGradient(-r, -r, r, r);
      ring.addColorStop(0, accent);
      ring.addColorStop(0.5, '#a78bfa');
      ring.addColorStop(1, '#101828');
      g.strokeStyle = ring;
      g.lineWidth = size * 0.04;
      g.beginPath();
      g.arc(0, 0, r - size * 0.05, 0, Math.PI * 2);
      g.stroke();
      if (style === 'neon') {
        g.fillStyle = '#ffffff';
        g.beginPath();
        g.arc(r - size * 0.05, 0, size * 0.025, 0, Math.PI * 2);
        g.fill();
      }
      g.restore();
    } else if (style === 'pulse') {
      for (let i = 0; i < 3; i++) {
        const p = (phase + i / 3) % 1;
        g.strokeStyle = accent;
        g.globalAlpha = 1 - p;
        g.lineWidth = size * (0.015 + 0.02 * (1 - p));
        g.beginPath();
        g.arc(cx, cy, r * (0.52 + 0.44 * p), 0, Math.PI * 2);
        g.stroke();
      }
      g.globalAlpha = 1;
    } else if (style === 'rainbow') {
      const hue = (phase * 360) % 360;
      g.strokeStyle = `hsl(${hue}, 92%, 62%)`;
      g.lineWidth = size * 0.045;
      g.beginPath();
      g.arc(cx, cy, r - size * 0.05, 0, Math.PI * 2);
      g.stroke();
    }

    // Tag
    g.textAlign = 'center';
    g.textBaseline = 'middle';
    g.fillStyle = accent;
    g.font = `700 ${Math.round(size * 0.06)}px ui-monospace, monospace`;
    g.fillText('DG01 // BADGE', cx, cy - size * 0.22);

    // Title
    const title = (cyberTitle.value || 'DG01').trim();
    let tSize = Math.round(size * (0.145 + (style === 'static' ? 0 : 0.01 * pulse)));
    g.fillStyle = '#ffffff';
    g.font = `800 ${tSize}px system-ui, sans-serif`;
    while (g.measureText(title).width > size * 0.72 && tSize > 16) {
      tSize -= 2;
      g.font = `800 ${tSize}px system-ui, sans-serif`;
    }
    g.fillText(title, cx, cy);

    // Divider
    g.strokeStyle = accent;
    g.lineWidth = 3;
    g.lineCap = 'round';
    const barHalf = size * (0.15 + (style === 'static' ? 0.05 : 0.07 * pulse));
    g.beginPath();
    g.moveTo(cx - barHalf, cy + size * 0.11);
    g.lineTo(cx + barHalf, cy + size * 0.11);
    g.stroke();

    // Subtitle
    const sub = (cyberSubtitle.value || '@cyberbadge').trim();
    let sSize = Math.round(size * 0.068);
    g.fillStyle = '#cbd5e1';
    g.font = `500 ${sSize}px ui-monospace, monospace`;
    while (g.measureText(sub).width > size * 0.74 && sSize > 12) {
      sSize -= 1;
      g.font = `500 ${sSize}px ui-monospace, monospace`;
    }
    g.fillText(sub, cx, cy + size * 0.22);
  }

  function renderPhoto(g, size) {
    g.fillStyle = '#05070c';
    g.fillRect(0, 0, size, size);
    g.imageSmoothingEnabled = !photoPixelated.checked;

    if (!state.photoImage) {
      g.fillStyle = '#94a3b8';
      g.textAlign = 'center';
      g.textBaseline = 'middle';
      g.font = `600 ${Math.round(size * 0.07)}px system-ui, sans-serif`;
      g.fillText('Choose an image', size / 2, size / 2 - 10);
      g.font = `500 ${Math.round(size * 0.055)}px ui-monospace, monospace`;
      g.fillStyle = '#38bdf8';
      g.fillText(`${size}×${size} circle`, size / 2, size / 2 + 16);
      return;
    }

    const img = state.photoImage;
    const baseScale = Math.max(size / img.width, size / img.height);
    const scale = baseScale * (Number(photoZoom.value) / 100);
    const dw = img.width * scale;
    const dh = img.height * scale;
    const dx = (size - dw) / 2 + (Number(photoPanX.value) / 100) * (size * 0.5);
    const dy = (size - dh) / 2 + (Number(photoPanY.value) / 100) * (size * 0.5);
    g.drawImage(img, dx, dy, dw, dh);
  }

  function renderSolid(g, size) {
    g.fillStyle = solidColor.value || '#ef4444';
    g.fillRect(0, 0, size, size);
  }

  function renderFrameAt(g, size, phase) {
    if (state.mode === 'pocketwatch') renderPocketwatch(g, size, phase);
    else if (state.mode === 'cyber') renderCyber(g, size, phase);
    else if (state.mode === 'photo') renderPhoto(g, size);
    else renderSolid(g, size);
  }

  // --- Encoders (JPEG <= 38 KiB & RIFF/AVI MJPEG) ---
  function canvasToJpegBytes(c, maxBytes = 38000) {
    for (const q of [0.88, 0.78, 0.68, 0.56, 0.44, 0.32]) {
      const dataUrl = c.toDataURL('image/jpeg', q);
      const b64 = dataUrl.split(',')[1];
      const bin = atob(b64);
      const bytes = new Uint8Array(bin.length);
      for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
      if (bytes.length <= maxBytes) return bytes;
    }
    const b64 = c.toDataURL('image/jpeg', 0.25).split(',')[1];
    const bin = atob(b64);
    const bytes = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
    return bytes;
  }

  function buildMjpegAvi(jpegFrames, width, height, fps) {
    const padded = jpegFrames.map((f) => f.length + (f.length & 1));
    const moviData = padded.reduce((a, b) => a + b, 0);
    const maxFrame = Math.max(...padded);
    const total = 232 + moviData + jpegFrames.length * 24;
    const buf = new ArrayBuffer(total);
    const bytes = new Uint8Array(buf);
    const dv = new DataView(buf);
    let off = 0;

    const str = (s) => { for (let i = 0; i < s.length; i++) bytes[off++] = s.charCodeAt(i); };
    const u32 = (v) => { dv.setUint32(off, v >>> 0, true); off += 4; };
    const u16 = (v) => { dv.setUint16(off, v & 0xffff, true); off += 2; };

    str('RIFF'); const riffPos = off; u32(0); str('AVI ');
    str('LIST'); const hdrlPos = off; u32(0); str('hdrl');
    str('avih'); u32(56);
    u32(Math.round(1e6 / fps)); u32(maxFrame * fps); u32(0); u32(0x0910);
    u32(jpegFrames.length); u32(0); u32(1); u32(maxFrame); u32(width); u32(height);
    u32(0); u32(0); u32(0); u32(0);

    str('LIST'); const strlPos = off; u32(0); str('strl');
    str('strh'); u32(56); str('vids'); str('MJPG'); u32(0); u16(0); u16(0);
    u32(0); u32(1000); u32(fps * 1000); u32(0); u32(jpegFrames.length);
    u32(maxFrame); u32(0xffffffff); u32(0); u16(0); u16(0); u16(width); u16(height);

    str('strf'); u32(40); u32(40); u32(width); u32(height); u16(1); u16(24);
    str('MJPG'); u32(maxFrame); u32(0); u32(0); u32(0); u32(0);

    dv.setUint32(strlPos, off - strlPos - 4, true);
    dv.setUint32(hdrlPos, off - hdrlPos - 4, true);

    str('LIST'); const moviPos = off; u32(0);
    const moviStart = off; str('movi');
    const offsets = [];
    for (const f of jpegFrames) {
      offsets.push(off - moviStart);
      str('00dc'); u32(f.length);
      bytes.set(f, off); off += f.length;
      if (f.length & 1) bytes[off++] = 0;
    }
    dv.setUint32(moviPos, off - moviPos - 4, true);

    str('idx1'); u32(jpegFrames.length * 16);
    for (let i = 0; i < jpegFrames.length; i++) {
      str('00dc'); u32(0x10); u32(offsets[i]); u32(jpegFrames[i].length);
    }
    dv.setUint32(riffPos, off - 8, true);
    return bytes.subarray(0, off);
  }

  function isAnimatedMode() {
    return state.mode === 'pocketwatch' || (state.mode === 'cyber' && cyberStyle.value !== 'static');
  }

  function generateCurrentAviBytes() {
    const size = state.size;
    const frameCount = 16;
    const fps = Number(pwFps.value) || 8;
    const offscreen = document.createElement('canvas');
    offscreen.width = size;
    offscreen.height = size;
    const og = offscreen.getContext('2d');
    const jpegs = [];
    for (let i = 0; i < frameCount; i++) {
      renderFrameAt(og, size, i / frameCount);
      jpegs.push(canvasToJpegBytes(offscreen, 22000));
    }
    return buildMjpegAvi(jpegs, size, size, fps);
  }

  function triggerDownload(bytes, filename, mime) {
    const blob = new Blob([bytes], { type: mime });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = filename;
    a.click();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
  }

  // --- Protocol Inspector & Clock Update ---
  function updateMetaAndInspector() {
    const now = new Date();
    const hh = String(now.getHours()).padStart(2, '0');
    const mm = String(now.getMinutes()).padStart(2, '0');
    clockOverlay.textContent = `${hh}:${mm}`;
    clockOverlay.hidden = !toggleClock.checked;

    hexTimeEl.textContent = toHex(buildSyncTimeFrame(now));

    const jpg = canvasToJpegBytes(canvas, 38000);
    const anim = isAnimatedMode();
    const estBytes = anim ? jpg.length * 12 : jpg.length;
    hexStartEl.textContent = toHex(buildBg02StartFrame(estBytes + 4, anim));

    const label = {
      pocketwatch: 'Pocketwatch Gears',
      cyber: `Cyber Badge (${cyberStyle.value})`,
      photo: 'Photo Crop',
      solid: 'Solid Color'
    }[state.mode];
    previewMeta.textContent = anim
      ? `${state.size}×${state.size} • ${label} • ~${Math.round(estBytes / 1024)} KiB AVI @ ${pwFps.value} FPS`
      : `${state.size}×${state.size} • ${label} • ${(jpg.length / 1024).toFixed(1)} KiB JPEG`;
  }

  // --- Animation Loop ---
  let lastTick = performance.now();
  function tick(now) {
    const dt = (now - lastTick) / 1000;
    lastTick = now;
    if (!state.reducedMotion && isAnimatedMode()) {
      const speed = (Number(pwFps.value) || 8) / 16;
      state.phase = (state.phase + dt * speed) % 1;
    }
    renderFrameAt(ctx, state.size, state.phase);
    requestAnimationFrame(tick);
  }

  // --- UI Event Wiring ---
  modeButtons.forEach((btn) => {
    btn.addEventListener('click', () => {
      state.mode = btn.dataset.mode;
      modeButtons.forEach((b) => b.setAttribute('aria-selected', String(b === btn)));
      Object.entries(panels).forEach(([key, el]) => { el.hidden = key !== state.mode; });
      renderFrameAt(ctx, state.size, state.phase);
      updateMetaAndInspector();
    });
  });

  resSelect.addEventListener('change', () => {
    state.size = Number(resSelect.value);
    canvas.width = state.size;
    canvas.height = state.size;
    renderFrameAt(ctx, state.size, state.phase);
    updateMetaAndInspector();
  });

  [toggleClock, pwTheme, pwHands, cyberTitle, cyberSubtitle, cyberStyle, photoPixelated, solidColor].forEach((el) => {
    el.addEventListener('input', () => { renderFrameAt(ctx, state.size, state.phase); updateMetaAndInspector(); });
    el.addEventListener('change', () => { renderFrameAt(ctx, state.size, state.phase); updateMetaAndInspector(); });
  });

  pwFps.addEventListener('input', () => {
    pwFpsVal.textContent = `${pwFps.value} FPS`;
    updateMetaAndInspector();
  });

  cyberSwatches.forEach((sw) => {
    sw.addEventListener('click', () => {
      cyberAccent.value = sw.dataset.color;
      cyberSwatches.forEach((s) => s.setAttribute('aria-pressed', String(s === sw)));
      renderFrameAt(ctx, state.size, state.phase);
      updateMetaAndInspector();
    });
  });

  photoFile.addEventListener('change', () => {
    const f = photoFile.files?.[0];
    if (!f) return;
    const img = new Image();
    img.onload = () => {
      state.photoImage = img;
      renderFrameAt(ctx, state.size, state.phase);
      updateMetaAndInspector();
    };
    img.src = URL.createObjectURL(f);
  });

  [photoZoom, photoPanX, photoPanY].forEach((el) => {
    el.addEventListener('input', () => {
      photoZoomVal.textContent = `${(Number(photoZoom.value) / 100).toFixed(2)}×`;
      renderFrameAt(ctx, state.size, state.phase);
      updateMetaAndInspector();
    });
  });

  btnDownloadJpg.addEventListener('click', () => {
    renderFrameAt(ctx, state.size, state.phase);
    const jpg = canvasToJpegBytes(canvas, 38000);
    triggerDownload(jpg, `badge_${state.size}x${state.size}.jpg`, 'image/jpeg');
  });

  btnDownloadAvi.addEventListener('click', () => {
    const avi = generateCurrentAviBytes();
    triggerDownload(avi, `badge_${state.size}x${state.size}.avi`, 'video/avi');
  });

  // --- Live Web Bluetooth (Chrome / Edge) ---
  const BLE = {
    SVC: '7e400001-b5a3-f393-e0a9-e50e24dcca9d',
    TX: '7e400002-b5a3-f393-e0a9-e50e24dcca9d',
    RX: '7e400003-b5a3-f393-e0a9-e50e24dcca9d',
    BAT_SVC: 0x180f,
    BAT_CHAR: 0x2a19,
    device: null,
    tx: null,
    rx: null,
    maxChunk: 5000,
    waiter: null
  };

  async function bleWrite(bytes) {
    const mtu = 480;
    for (let i = 0; i < bytes.length; i += mtu) {
      await BLE.tx.writeValueWithoutResponse(bytes.subarray(i, i + mtu));
    }
  }

  function bleExpect(predicate, timeoutMs = 12000) {
    return new Promise((resolve, reject) => {
      const timer = setTimeout(() => { BLE.waiter = null; reject(new Error('BLE timeout')); }, timeoutMs);
      BLE.waiter = (pkt) => {
        if (predicate(pkt)) {
          clearTimeout(timer);
          BLE.waiter = null;
          resolve(pkt);
        }
      };
    });
  }

  function onBleNotify(ev) {
    const v = ev.target.value;
    const pkt = new Uint8Array(v.buffer, v.byteOffset, v.byteLength);
    if (pkt.length >= 8 && pkt[0] === 0xcd) {
      const ack = new Uint8Array([0xdc, 0x00, 0x05, pkt[3], pkt[5], ...u16be(pkt.length), 0x01]);
      bleWrite(ack).catch(() => {});
    }
    if (BLE.waiter) BLE.waiter(pkt);
  }

  btnBleConnect.addEventListener('click', async () => {
    if (!navigator.bluetooth) {
      bleStatus.textContent = 'Web Bluetooth requires Chrome or Edge. Use the native Android app on mobile!';
      return;
    }
    try {
      bleStatus.textContent = 'Selecting badge…';
      const dev = await navigator.bluetooth.requestDevice({
        filters: [{ manufacturerData: [{ companyIdentifier: 0xaa01 }] }],
        optionalServices: [BLE.SVC, BLE.BAT_SVC]
      });
      const server = await dev.gatt.connect();
      const svc = await server.getPrimaryService(BLE.SVC);
      BLE.tx = await svc.getCharacteristic(BLE.TX);
      BLE.rx = await svc.getCharacteristic(BLE.RX);
      BLE.rx.addEventListener('characteristicvaluechanged', onBleNotify);
      await BLE.rx.startNotifications();
      BLE.device = dev;

      dev.addEventListener('gattserverdisconnected', () => {
        bleStatus.textContent = 'Badge disconnected.';
        bleControls.hidden = true;
      }, { once: true });

      bleStatName.textContent = (dev.name || 'DG01/BG02').replace(/\0+$/, '');
      bleControls.hidden = false;
      bleStatus.textContent = 'Connected over BLE!';

      try {
        const batSvc = await server.getPrimaryService(BLE.BAT_SVC);
        const batCh = await batSvc.getCharacteristic(BLE.BAT_CHAR);
        const batVal = await batCh.readValue();
        bleStatBat.textContent = `Battery: ${batVal.getUint8(0)}%`;
      } catch {}

      // Query dial specs (32/2) & free storage (32/4)
      try {
        const pSpec = bleExpect((p) => p[0] === 0xcd && p[3] === 0x20 && p[5] === 0x02, 4000);
        await bleWrite(buildProtocolFrame(0x20, 0x02));
        const spec = await pSpec;
        const w = readU16be(spec, 10);
        const mc = spec.length >= 40 ? readU16be(spec, 38) : 5000;
        if (w === 240 || w === 360) {
          resSelect.value = String(w);
          resSelect.dispatchEvent(new Event('change'));
        }
        if (mc > 4) BLE.maxChunk = mc;
      } catch {}

      try {
        const pFree = bleExpect((p) => p[0] === 0xcd && p[3] === 0x20 && p[5] === 0x04, 4000);
        await bleWrite(buildProtocolFrame(0x20, 0x04));
        const freePkt = await pFree;
        if (freePkt.length >= 16) {
          bleStatStorage.textContent = `Free: ${Math.round(readU32be(freePkt, 12) / 1024)} KiB`;
        }
      } catch {}
    } catch (err) {
      bleStatus.textContent = `Connect cancelled/failed: ${err.message}`;
    }
  });

  btnBleFind.addEventListener('click', async () => {
    if (!BLE.tx) return;
    await bleWrite(new Uint8Array([0xcd, 0x00, 0x06, 0x12, 0x01, 0x0b, 0x00, 0x01, 0x01]));
    bleStatus.textContent = 'Find Badge alert sent!';
  });

  btnBleTime.addEventListener('click', async () => {
    if (!BLE.tx) return;
    await bleWrite(buildSyncTimeFrame(new Date()));
    bleStatus.textContent = 'Local time synced!';
  });

  btnBlePush.addEventListener('click', async () => {
    if (!BLE.tx) return;
    try {
      const anim = isAnimatedMode();
      const raw = anim ? generateCurrentAviBytes() : canvasToJpegBytes(canvas, 38000);
      const payload = new Uint8Array(4 + raw.length);
      payload.set(u32be(raw.length), 0);
      payload.set(raw, 4);

      let token = 0x000015a2;
      try {
        const pTok = bleExpect((p) => p[0] === 0xcd && p[3] === 0x20 && p[5] === 0x03, 3000);
        await bleWrite(buildProtocolFrame(0x20, 0x03));
        const tokPkt = await pTok;
        if (tokPkt.length >= 14) token = readU32be(tokPkt, 10);
      } catch {}

      bleProgress.hidden = false;
      bleProgress.value = 0;
      bleStatus.textContent = `Uploading ${anim ? 'AVI' : 'JPEG'} (${(payload.length / 1024).toFixed(1)} KiB)…`;

      const waitStatus = (want) => bleExpect((p) => {
        if (p[0] !== 0xcd || p.length < 12 || p[3] !== 0x20 || p[5] !== 0x01) return false;
        const code = readU32be(p, 8);
        if (code === want) return true;
        if (code < 1000 || code >= 100000000) throw new Error(`Badge status ${code}`);
        return false;
      }, 15000);

      const pStart = waitStatus(1000);
      await bleWrite(buildBg02StartFrame(payload.length, anim, token));
      await pStart;

      const chunkSize = BLE.maxChunk;
      const totalChunks = Math.ceil(payload.length / chunkSize);
      for (let seq = 1; seq <= totalChunks; seq++) {
        const slice = payload.subarray((seq - 1) * chunkSize, seq * chunkSize);
        const body = new Uint8Array(2 + slice.length + 4);
        body.set(u16be(seq), 0);
        body.set(slice, 2);
        let sum = 0;
        for (let i = 0; i < 2 + slice.length; i++) sum = (sum + body[i]) >>> 0;
        body.set(u32be(sum), 2 + slice.length);
        const pAck = waitStatus(1000 + seq);
        await bleWrite(buildProtocolFrame(0x1f, 0x01, body));
        await pAck;
        bleProgress.value = Math.round((seq / totalChunks) * 100);
      }

      let totalSum = 0;
      for (let i = 0; i < payload.length; i++) totalSum = (totalSum + payload[i]) >>> 0;
      const pFin = waitStatus(2);
      await bleWrite(buildProtocolFrame(0x1f, 0x03, u32be(totalSum)));
      await pFin;
      bleStatus.textContent = `Uploaded ${anim ? 'animation' : 'image'} to badge!`;
    } catch (err) {
      bleStatus.textContent = `Upload error: ${err.message}`;
    }
  });

  // Initial render & periodic clock update
  renderFrameAt(ctx, state.size, 0);
  updateMetaAndInspector();
  setInterval(updateMetaAndInspector, 1000);
  requestAnimationFrame(tick);
})();
