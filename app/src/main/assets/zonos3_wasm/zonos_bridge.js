import { ComputePool, SPAWN_COMPUTE } from './engine/runtime/host/compute.js';

const BRIDGE = window.SesimWasmNative;

const workers = { speech: null, decoder: null, encoder: null };
let catalog = null;
let loaded = false;
let broken = false;
let activeJob = null;
let lastEncoderBaseUrl = null;

function notifyReadyIfDone() {
  if (!loaded && workers.speech?.ready && workers.decoder?.ready) {
    loaded = true;
    const info = {
      build: workers.speech.build?.build ?? 'unknown',
      threads: (workers.speech.build?.threads ?? 1) + (workers.decoder.build?.threads ?? 1),
      speechBuild: workers.speech.build?.build ?? '',
      speechThreads: workers.speech.build?.threads ?? 1,
      decoderBuild: workers.decoder.build?.build ?? '',
      decoderThreads: workers.decoder.build?.threads ?? 1,
      crossOriginIsolated: Boolean(self.crossOriginIsolated),
      sampleRate: workers.decoder.build?.sampleRate ?? 44100,
      languages: catalog?.languages ?? [],
      limits: catalog?.limits ?? null,
    };
    BRIDGE?.onEngineReady(JSON.stringify(info));
  }
}

function reportLoadProgress() {
  if (loaded) return;
  const sp = workers.speech?.progress ?? { done: 0, total: 0 };
  const dc = workers.decoder?.progress ?? { done: 0, total: 0 };
  const speechTotal = sp.total > 0 ? sp.total : 1046500000;
  const decoderTotal = dc.total > 0 ? dc.total : 163050000;
  const done = (sp.done || 0) + (dc.done || 0);
  const total = speechTotal + decoderTotal;
  const speechFrac = Math.min(1, (sp.done || 0) / speechTotal);
  const decoderFrac = Math.min(1, (dc.done || 0) / decoderTotal);
  const fraction = workers.speech?.ready
    ? Math.min(1, 0.86 + decoderFrac * 0.14)
    : Math.min(0.86, speechFrac * 0.86);
  BRIDGE?.onLoadProgress(fraction, done, total);
}

function crash(message) {
  broken = true;
  loaded = false;
  for (const key of Object.keys(workers)) {
    const b = workers[key];
    if (b) {
      if (b.bootTimer) clearTimeout(b.bootTimer);
      b.worker?.terminate();
      b.pool?.terminate();
      workers[key] = null;
    }
  }
  BRIDGE?.onEngineFatal(String(message || 'ZONOS3-Mini WASM motoru durdu.'));
}

function startWorker(name, directory, modelBaseUrl, threads, forcedBuild, extraRoutes = {}) {
  if (workers[name]) {
    if (workers[name].bootTimer) clearTimeout(workers[name].bootTimer);
    workers[name].worker?.terminate();
    workers[name].pool?.terminate();
    workers[name] = null;
  }
  const worker = new Worker(new URL(`./engine/${name}.js`, import.meta.url), {
    type: 'module',
    name: `sesim-zonos3-${directory}`,
  });
  const pool = new ComputePool((msg) => crash(msg));
  const bundle = {
    worker,
    pool,
    directory,
    build: null,
    progress: { done: 0, total: 0 },
    ready: null,
    bootTimer: null,
  };

  const clearBootTimer = () => {
    if (bundle.bootTimer) {
      clearTimeout(bundle.bootTimer);
      bundle.bootTimer = null;
    }
  };

  bundle.bootTimer = setTimeout(() => {
    if (!broken && !bundle.build && !bundle.ready) {
      const msg = `WASM çalışanı (${name}) 15 saniye içinde başlatılamadı.`;
      if (extraRoutes.error) {
        extraRoutes.error({ message: msg });
      } else {
        crash(msg);
      }
    }
  }, 15000);

  const routes = {
    [SPAWN_COMPUTE]: (msg) => pool.spawn(msg),
    runtime: (msg) => {
      clearBootTimer();
      bundle.build = msg;
    },
    warning: (msg) => {
      console.warn('[ZONOS3]', msg.message);
    },
    progress: (msg) => {
      clearBootTimer();
      bundle.progress = msg;
      reportLoadProgress();
    },
    ready: (msg) => {
      clearBootTimer();
      bundle.ready = msg;
      if (msg.catalog) catalog = msg.catalog;
      extraRoutes.onBundleReady?.(msg);
      notifyReadyIfDone();
    },
    error: (msg) => {
      clearBootTimer();
      if (!loaded) {
        crash(msg.message);
      } else if (activeJob && (!msg.job || msg.job === activeJob.id)) {
        const jid = activeJob.id;
        activeJob = null;
        BRIDGE?.onGenerationError(jid, String(msg.message || 'Üretim hatası'));
      }
    },
    fatal: (msg) => {
      clearBootTimer();
      if (activeJob) {
        const jid = activeJob.id;
        activeJob = null;
        BRIDGE?.onGenerationError(jid, String(msg.message || 'Kritik WASM hatası'));
      }
      crash(msg.message);
    },
    ...extraRoutes,
  };

  worker.onmessage = ({ data }) => {
    clearBootTimer();
    if (!broken && data?.type) {
      routes[data.type]?.(data);
    }
  };
  worker.onerror = (ev) => {
    clearBootTimer();
    const errMsg = ev?.message || `Worker hatası (${name})`;
    if (extraRoutes.error) {
      extraRoutes.error({ message: errMsg });
    } else {
      crash(errMsg);
    }
  };

  const modelUrl = new URL(`${directory}/`, modelBaseUrl).href;
  worker.postMessage({
    type: 'load',
    modelUrl,
    threads,
    build: forcedBuild || null,
    variant: directory,
  });

  workers[name] = bundle;
  return bundle;
}

function parseWavToMonoFloat32(arrayBuffer) {
  const view = new DataView(arrayBuffer);
  if (view.byteLength < 44) {
    throw new Error('Geçersiz WAV dosyası (çok kısa).');
  }
  const riff = String.fromCharCode(view.getUint8(0), view.getUint8(1), view.getUint8(2), view.getUint8(3));
  const wave = String.fromCharCode(view.getUint8(8), view.getUint8(9), view.getUint8(10), view.getUint8(11));
  if (riff !== 'RIFF' || wave !== 'WAVE') {
    throw new Error('Ses dosyası RIFF/WAVE formatında değil.');
  }

  let offset = 12;
  let audioFormat = 1;
  let numChannels = 1;
  let sampleRate = 44100;
  let bitsPerSample = 16;
  let dataOffset = -1;
  let dataLength = 0;

  while (offset + 8 <= view.byteLength) {
    const chunkId = String.fromCharCode(
      view.getUint8(offset),
      view.getUint8(offset + 1),
      view.getUint8(offset + 2),
      view.getUint8(offset + 3)
    );
    const chunkSize = view.getUint32(offset + 4, true);
    const bodyStart = offset + 8;

    if (chunkId === 'fmt ' && bodyStart + 16 <= view.byteLength) {
      audioFormat = view.getUint16(bodyStart, true);
      numChannels = Math.max(1, view.getUint16(bodyStart + 2, true));
      sampleRate = view.getUint32(bodyStart + 4, true);
      bitsPerSample = view.getUint16(bodyStart + 14, true);
    } else if (chunkId === 'data') {
      dataOffset = bodyStart;
      dataLength = Math.min(chunkSize, view.byteLength - bodyStart);
      break;
    }

    offset = bodyStart + chunkSize + (chunkSize % 2);
  }

  if (dataOffset < 0 || dataLength <= 0) {
    throw new Error('WAV dosyasında ses verisi bulunamadı.');
  }

  const bytesPerSample = Math.max(1, bitsPerSample / 8);
  const frameSize = bytesPerSample * numChannels;
  const frameCount = Math.floor(dataLength / frameSize);
  const mono = new Float32Array(frameCount);

  for (let i = 0; i < frameCount; i++) {
    let sum = 0;
    const frameBase = dataOffset + i * frameSize;
    for (let ch = 0; ch < numChannels; ch++) {
      const samplePos = frameBase + ch * bytesPerSample;
      let val = 0;
      if (audioFormat === 3 && bitsPerSample === 32) {
        val = view.getFloat32(samplePos, true);
      } else if (bitsPerSample === 16) {
        val = view.getInt16(samplePos, true) / 32768.0;
      } else if (bitsPerSample === 24) {
        const b0 = view.getUint8(samplePos);
        const b1 = view.getUint8(samplePos + 1);
        const b2 = view.getInt8(samplePos + 2);
        val = ((b2 << 16) | (b1 << 8) | b0) / 8388608.0;
      } else if (bitsPerSample === 32) {
        val = view.getInt32(samplePos, true) / 2147483648.0;
      } else if (bitsPerSample === 8) {
        val = (view.getUint8(samplePos) - 128) / 128.0;
      }
      sum += val;
    }
    mono[i] = sum / numChannels;
  }

  return { samples: mono, sampleRate };
}

function uint8ToBase64(bytes) {
  let binary = '';
  const step = 0x8000;
  for (let i = 0; i < bytes.length; i += step) {
    binary += String.fromCharCode(...bytes.subarray(i, i + step));
  }
  return btoa(binary);
}

function sendWavToAndroid(jobId, wavBytes, stopped, samplesCount, decodeMs, networkRequests) {
  const chunkSize = 65536;
  const totalChunks = Math.max(1, Math.ceil(wavBytes.length / chunkSize));
  for (let idx = 0; idx < totalChunks; idx++) {
    const start = idx * chunkSize;
    const end = Math.min(wavBytes.length, start + chunkSize);
    const slice = wavBytes.subarray(start, end);
    BRIDGE?.onWavChunk(jobId, idx, totalChunks, uint8ToBase64(slice));
  }
  BRIDGE?.onWavComplete(jobId, Boolean(stopped), samplesCount, decodeMs, networkRequests);
}

async function encodeClipWithEncoderWorker(jobId, modelBaseUrl, samples, clipRate, threads) {
  return new Promise((resolve, reject) => {
    let settled = false;
    const cleanup = () => {
      if (workers.encoder) {
        workers.encoder.worker?.terminate();
        workers.encoder.pool?.terminate();
        workers.encoder = null;
      }
    };
    const fail = (err) => {
      if (settled) return;
      settled = true;
      cleanup();
      reject(new Error(String(err)));
    };

    startWorker('encoder', 'encoder', modelBaseUrl, threads, null, {
      progress: ({ done, total }) => {
        const pct = total > 0 ? Math.round((done / total) * 100) : 0;
        BRIDGE?.onGenerationProgress(jobId, `encoder_load_${pct}`, 0, 0, 0);
      },
      ready: () => {
        BRIDGE?.onGenerationProgress(jobId, 'encoding_clip', 0, 0, 0);
        const copy = samples.slice();
        workers.encoder.worker.postMessage(
          { type: 'encode', job: jobId, clip: copy, clipRate },
          [copy.buffer]
        );
      },
      encoding: ({ steps, total }) => {
        BRIDGE?.onGenerationProgress(jobId, `encoding_clip_${steps}_${total}`, steps, 0, 0);
      },
      encoded: ({ codes }) => {
        if (settled) return;
        settled = true;
        cleanup();
        resolve(codes);
      },
      error: ({ message }) => fail(message),
      fatal: ({ message }) => fail(message),
    });
  });
}

window.ZonosBridge = {
  initEngine(modelBaseUrl, totalThreads = 4, forcedBuild = '') {
    try {
      broken = false;
      loaded = false;
      catalog = null;
      lastEncoderBaseUrl = modelBaseUrl;

      const cores = navigator.hardwareConcurrency || 4;
      const budget = Math.max(1, Math.min(totalThreads || 4, Math.min(6, cores)));
      const speechThreads = Math.max(1, Math.ceil(budget * 0.65));
      const decoderThreads = Math.max(1, budget - speechThreads);

      const startDecoderAndWireChannels = () => {
        if (broken || !workers.speech?.worker) return;
        startWorker('decoder', 'codec', modelBaseUrl, decoderThreads, forcedBuild, {
          audio: (msg) => {
            if (activeJob && msg.job === activeJob.id) {
              activeJob.samples = msg.samples || 0;
              const currentStage = activeJob.stage === 'finalizing' ? 'finalizing' : (activeJob.stage || 'decoding');
              const elapsed = Math.max(activeJob.speechMs || 0, msg.decodeMs || 0, performance.now() - activeJob.startedAt);
              BRIDGE?.onGenerationProgress(
                msg.job,
                currentStage,
                activeJob.rows || 0,
                elapsed,
                activeJob.samples
              );
            }
          },
          done: (msg) => {
            if (!activeJob || msg.job !== activeJob.id) return;
            const jid = msg.job;
            activeJob = null;
            const wav = msg.wav instanceof Uint8Array ? msg.wav : new Uint8Array(msg.wav || []);
            sendWavToAndroid(
              jid,
              wav,
              msg.stopped,
              msg.samples || 0,
              msg.decodeMs || 0,
              msg.networkRequests || 0
            );
          },
        });

        // Connect speech -> decoder and attach a headless sink to decoder's audio port
        const speechDecoderChannel = new MessageChannel();
        workers.speech.worker.postMessage(
          { type: 'decoder', port: speechDecoderChannel.port1 },
          [speechDecoderChannel.port1]
        );
        workers.decoder.worker.postMessage(
          { type: 'speech', port: speechDecoderChannel.port2 },
          [speechDecoderChannel.port2]
        );

        const dummyAudioChannel = new MessageChannel();
        dummyAudioChannel.port2.onmessage = () => {};
        workers.decoder.worker.postMessage(
          { type: 'audio', port: dummyAudioChannel.port1 },
          [dummyAudioChannel.port1]
        );
      };

      // Load speech (~997 MB) first, then codec (~156 MB) sequentially to prevent WebView RAM spikes
      startWorker('speech', 'speech', modelBaseUrl, speechThreads, forcedBuild, {
        onBundleReady: () => {
          startDecoderAndWireChannels();
        },
        step: (msg) => {
          if (activeJob && msg.job === activeJob.id) {
            activeJob.rows = msg.rows ?? activeJob.rows ?? 0;
            activeJob.stage = msg.stage || 'speak';
            activeJob.speechMs = msg.speechMs || (performance.now() - activeJob.startedAt);
            BRIDGE?.onGenerationProgress(
              msg.job,
              activeJob.stage,
              activeJob.rows,
              activeJob.speechMs,
              activeJob.samples || 0
            );
          }
        },
        spoken: (msg) => {
          if (activeJob && msg.job === activeJob.id) {
            activeJob.rows = msg.rows ?? activeJob.rows ?? 0;
            activeJob.stage = 'finalizing';
            activeJob.speechMs = msg.speechMs || (performance.now() - activeJob.startedAt);
            BRIDGE?.onGenerationProgress(
              msg.job,
              'finalizing',
              activeJob.rows,
              activeJob.speechMs,
              activeJob.samples || 0
            );
          }
        },
      });
    } catch (e) {
      crash(e?.message || String(e));
    }
  },

  async synthesize(jobId, requestJson, clipUrl, modelBaseUrl) {
    if (!loaded || broken || !workers.speech || !workers.decoder) {
      BRIDGE?.onGenerationError(jobId, 'ZONOS3-Mini motoru henüz belleğe yüklenmedi.');
      return;
    }
    try {
      activeJob = {
        id: jobId,
        rows: 0,
        samples: 0,
        speechMs: 0,
        stage: 'preparing_clip',
        startedAt: performance.now(),
        stopped: false,
      };
      BRIDGE?.onGenerationProgress(jobId, 'preparing_clip', 0, 0, 0);
      const request = JSON.parse(requestJson);
      let samples = new Float32Array(0);
      let clipRate = 0;

      if (clipUrl) {
        const resp = await fetch(clipUrl, { cache: 'no-store' });
        if (!resp.ok) {
          throw new Error(`Referans ses okunamadı (HTTP ${resp.status})`);
        }
        const buf = await resp.arrayBuffer();
        const parsed = parseWavToMonoFloat32(buf);
        const engineLimit = catalog?.limits?.max_clip_seconds || 60;
        const maxSec = request?.speaker?.kind === 'clip'
          ? Math.min(engineLimit, 18)
          : engineLimit;
        const maxSamples = Math.floor(maxSec * parsed.sampleRate);
        samples = parsed.samples.length > maxSamples
          ? parsed.samples.subarray(0, maxSamples)
          : parsed.samples;
        clipRate = parsed.sampleRate;
      }

      if (activeJob?.stopped) {
        activeJob = null;
        BRIDGE?.onWavComplete(jobId, true, 0, 0, 0);
        return;
      }

      if (request?.speaker?.kind === 'codes') {
        const base = modelBaseUrl || lastEncoderBaseUrl;
        const codes = await encodeClipWithEncoderWorker(jobId, base, samples, clipRate, 2);
        const frameCount = Math.floor(codes.length / 10);
        const frames = new Array(frameCount);
        for (let i = 0; i < frameCount; i++) {
          frames[i] = Array.from(codes.subarray(i * 10, i * 10 + 10));
        }
        request.speaker.frames = frames;
        samples = new Float32Array(0);
        clipRate = 0;
      }

      if (activeJob?.stopped) {
        activeJob = null;
        BRIDGE?.onWavComplete(jobId, true, 0, 0, 0);
        return;
      }

      activeJob.stage = 'embed';
      BRIDGE?.onGenerationProgress(
        jobId,
        'embed',
        0,
        performance.now() - activeJob.startedAt,
        0
      );

      workers.speech.worker.postMessage(
        {
          type: 'generate',
          job: jobId,
          request: JSON.stringify(request),
          clip: samples,
          clipRate,
        },
        [samples.buffer]
      );
    } catch (e) {
      activeJob = null;
      BRIDGE?.onGenerationError(jobId, e?.message || String(e));
    }
  },

  stopJob(jobId) {
    if (activeJob && activeJob.id === jobId) {
      activeJob.stopped = true;
    }
    workers.speech?.worker?.postMessage({ type: 'stop', job: jobId });
  },

  dispose() {
    loaded = false;
    activeJob = null;
    for (const key of Object.keys(workers)) {
      const b = workers[key];
      if (b) {
        if (b.bootTimer) clearTimeout(b.bootTimer);
        b.worker?.terminate();
        b.pool?.terminate();
        workers[key] = null;
      }
    }
  },
};

BRIDGE?.onBridgeScriptReady();
