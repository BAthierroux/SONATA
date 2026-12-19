// ソN4TA! desktop: FX settings, in the same JSON shape the phone stores its builds in.
// pack() must follow core/include/sonata/params.h exactly (Kotlin FxParams.pack() does the same).

export const COUNT = 55;
export const EQ_BANDS = [31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000];

export const DEFAULT_FX = Object.freeze({
    tempo: 1, pitch: 0, rate: 1, keepVoice: false,
    eqOn: true, eq: [0, 0, 0, 0, 0, 0, 0, 0, 0, 0], preamp: 0, bass: 0,
    filterLow: 20, filterHigh: 20000, filterRes: 0,
    distDrive: 0, distTone: 0.5, distMix: 1,
    crushBits: 16, crushDown: 1, crushMix: 1, earrape: 0,
    chorusMix: 0, chorusRate: 0.8, chorusDepth: 0.5,
    flangerMix: 0, flangerRate: 0.25, flangerDepth: 0.6, flangerFeedback: 0.5,
    phaserMix: 0, phaserRate: 0.4, phaserDepth: 0.7, phaserFeedback: 0.4,
    tremoloDepth: 0, tremoloRate: 5, lofi: 0,
    echoMix: 0, echoTime: 350, echoFeedback: 0.35, echoPingPong: false, echoTone: 0.6,
    reverbMix: 0, reverbSize: 0.6, reverbDamp: 0.45, reverbPre: 18, reverbLowCut: 120,
    width: 1, orbit: 0, karaoke: 0, bypass: false,
});

/** fills in anything a build from an older phone version leaves out */
export function normalize(fx) {
    const out = { ...DEFAULT_FX, ...(fx || {}) };
    const eq = Array.isArray(out.eq) ? out.eq.slice(0, 10) : [];
    while (eq.length < 10) eq.push(0);
    out.eq = eq.map(Number);
    return out;
}

export function pack(fxIn) {
    const f = normalize(fxIn);
    const b = (v) => (v ? 1 : 0);
    const p = [
        b(f.bypass),
        f.tempo, f.pitch, f.rate, b(f.keepVoice),
        f.preamp, b(f.eqOn), ...f.eq,
        f.bass,
        f.filterLow, f.filterHigh, f.filterRes,
        f.distDrive, f.distTone, f.distMix,
        f.crushBits, f.crushDown, f.crushMix, f.earrape,
        f.chorusMix, f.chorusRate, f.chorusDepth,
        f.flangerMix, f.flangerRate, f.flangerDepth, f.flangerFeedback,
        f.phaserMix, f.phaserRate, f.phaserDepth, f.phaserFeedback,
        f.tremoloDepth, f.tremoloRate,
        f.lofi,
        f.echoMix, f.echoTime, f.echoFeedback, b(f.echoPingPong), f.echoTone,
        f.reverbMix, f.reverbSize, f.reverbDamp, f.reverbPre, f.reverbLowCut,
        f.width, f.orbit, f.karaoke,
    ];
    if (p.length !== COUNT) throw new Error('param layout drifted: ' + p.length);
    return new Float32Array(p.map(Number));
}

export const speedOf = (f) => (f.bypass ? 1 : (f.tempo || 1) * (f.rate || 1));

export function isNeutral(fxIn) {
    const f = normalize(fxIn);
    return TABS.every((t) => !t.active(f));
}

// ------------------------------------------------------------------ formatting

const f2 = (v) => Number(v).toFixed(2);
const pct = (v) => Math.round(v * 100) + '%';
const signed = (v, d) => (v > 0 ? '+' : v < 0 ? '−' : '±') + Math.abs(v).toFixed(d);
export const hz = (v) => (v >= 1000 ? (v / 1000).toFixed(1) + 'k' : String(Math.round(v)));
const rt60 = (size) => 0.25 * Math.pow(2, size * 5.3);

// ------------------------------------------------------------------ the effect strip

const EQ_PRESETS = [
    ['FLAT', [0, 0, 0, 0, 0, 0, 0, 0, 0, 0]],
    ['BASS', [6, 5, 3.5, 1.5, 0, 0, 0, 0, 0, 0]],
    ['V-SHAPE', [5, 3.5, 1.5, 0, -2, -2, 0, 2, 3.5, 4.5]],
    ['VOCAL', [-3, -2, -1, 0.5, 2, 3.5, 3, 1.5, 0, -1]],
    ['TREBLE', [0, 0, 0, 0, 0, 0.5, 1.5, 3, 4.5, 5.5]],
    ['LOUD', [4, 3, 1, 0, -1, 0, 0, 1, 3, 4]],
    ['WARM', [2, 2.5, 2, 1, 0, -0.5, -1, -2, -3, -4]],
    ['LO-FI', [-4, -1, 1, 1.5, 1, 0, -1.5, -4, -8, -10]],
];

/** name, size, damp, pre-delay ms, low cut Hz — the phone's rooms */
const ROOMS = [
    ['ROOM', 0.28, 0.5, 8, 150],
    ['PLATE', 0.45, 0.12, 0, 200],
    ['HALL', 0.6, 0.38, 25, 120],
    ['SLOWED', 0.72, 0.55, 25, 160],
    ['CATHEDRAL', 0.85, 0.3, 45, 110],
    ['SPACE', 1, 0.25, 80, 90],
];

const slider = (key, label, min, max, def, fmt, extra = {}) => ({ kind: 'slider', key, label, min, max, def, fmt, ...extra });
const log = (key, label, min, max, def, fmt) => ({ kind: 'log', key, label, min, max, def, fmt });
const toggle = (key, label, sub) => ({ kind: 'toggle', key, label, sub });
const steps = (key, values, fmt) => ({ kind: 'steps', key, values, fmt });
const presets = (items) => ({ kind: 'presets', items });

export const TABS = [
    {
        id: 'tempo', label: 'TEMPO', group: 'SPEED', sub: 'faster or slower, same key',
        active: (f) => f.tempo !== 1, readout: (f) => f2(f.tempo) + '×',
        reset: { tempo: 1 },
        controls: [
            slider('tempo', 'SPEED', 0.25, 3, 1, (v) => f2(v) + '×', { step: 0.01 }),
            steps('tempo', [0.5, 0.75, 0.9, 1, 1.1, 1.25, 1.5, 2], f2),
        ],
    },
    {
        id: 'pitch', label: 'PITCH', group: 'SPEED', sub: 'higher or lower, same speed',
        active: (f) => f.pitch !== 0, readout: (f) => signed(f.pitch, 1) + ' ST',
        reset: { pitch: 0 },
        controls: [
            slider('pitch', 'SEMITONES', -12, 12, 0, (v) => signed(v, 2) + ' ST', { step: 0.05 }),
            steps('pitch', [-5, -3, -2, -1, 0, 1, 2, 3, 5], (v) => signed(v, 0)),
            toggle('keepVoice', 'NATURAL VOICE', 'keeps singers sounding like themselves when pitching'),
        ],
    },
    {
        id: 'rate', label: 'RATE', group: 'SPEED', sub: 'vinyl: speed and pitch together',
        active: (f) => f.rate !== 1, readout: (f) => f2(f.rate) + '×',
        reset: { rate: 1 },
        controls: [
            slider('rate', 'RATE', 0.5, 2, 1, (v) => f2(v) + '×', { step: 0.01 }),
            steps('rate', [0.75, 0.8, 0.85, 0.9, 1, 1.15, 1.25, 1.35, 1.5], f2),
        ],
    },
    {
        id: 'eq', label: 'EQ', group: 'TONE', sub: 'ten bands',
        active: (f) => f.eqOn && (f.eq.some((v) => v !== 0) || f.preamp !== 0),
        readout: (f) => (!f.eqOn ? 'OFF' : f.eq.some((v) => v !== 0) || f.preamp !== 0 ? 'ON' : 'FLAT'),
        reset: { eq: [0, 0, 0, 0, 0, 0, 0, 0, 0, 0], preamp: 0 },
        controls: [
            toggle('eqOn', 'EQUALIZER'),
            { kind: 'eq' },
            presets(EQ_PRESETS.map(([n, curve]) => [n, () => ({ eq: curve.slice(), eqOn: true }), (f) => f.eq.every((v, i) => v === curve[i])])),
            slider('preamp', 'PREAMP', -12, 12, 0, (v) => signed(v, 1) + ' dB', { step: 0.5 }),
        ],
    },
    {
        id: 'bass', label: 'BASS', group: 'TONE', sub: 'low shelf boost',
        active: (f) => f.bass > 0, readout: (f) => '+' + f.bass.toFixed(1) + ' dB',
        reset: { bass: 0 },
        controls: [slider('bass', 'BOOST', 0, 15, 0, (v) => '+' + v.toFixed(1) + ' dB', { step: 0.5 })],
    },
    {
        id: 'filter', label: 'FILTER', group: 'TONE', sub: 'cut the lows or the highs',
        active: (f) => f.filterLow > 20 || f.filterHigh < 20000,
        readout: (f) => (f.filterLow > 20 || f.filterHigh < 20000 ? hz(f.filterLow) + '–' + hz(f.filterHigh) : 'OFF'),
        reset: { filterLow: 20, filterHigh: 20000, filterRes: 0 },
        controls: [
            presets([
                ['OFF', () => ({ filterLow: 20, filterHigh: 20000, filterRes: 0 })],
                ['UNDERWATER', () => ({ filterLow: 20, filterHigh: 600, filterRes: 0.3 })],
                ['NEXT ROOM', () => ({ filterLow: 20, filterHigh: 1200, filterRes: 0.1 })],
                ['PHONE', () => ({ filterLow: 400, filterHigh: 3400, filterRes: 0.2 })],
                ['RADIO', () => ({ filterLow: 250, filterHigh: 5000, filterRes: 0.15 })],
            ]),
            log('filterLow', 'LOW CUT', 20, 2000, 20, (v) => (v <= 20.5 ? 'OFF' : hz(v) + ' Hz')),
            log('filterHigh', 'HIGH CUT', 200, 20000, 20000, (v) => (v >= 19900 ? 'OFF' : hz(v) + ' Hz')),
            slider('filterRes', 'RESONANCE', 0, 1, 0, pct),
        ],
    },
    {
        id: 'distort', label: 'DISTORT', group: 'DIRT', sub: 'warm saturation to fuzz',
        active: (f) => f.distDrive > 0 && f.distMix > 0, readout: (f) => (f.distDrive > 0 && f.distMix > 0 ? pct(f.distDrive) : 'OFF'),
        reset: { distDrive: 0, distTone: 0.5, distMix: 1 },
        controls: [
            slider('distDrive', 'DRIVE', 0, 1, 0, pct),
            slider('distTone', 'TONE', 0, 1, 0.5, pct),
            slider('distMix', 'MIX', 0, 1, 1, pct),
        ],
    },
    {
        id: 'crush', label: 'BITCRUSH', group: 'DIRT', sub: 'fewer bits, lower sample rate',
        active: (f) => (f.crushBits < 16 || f.crushDown > 1) && f.crushMix > 0,
        readout: (f) => (!((f.crushBits < 16 || f.crushDown > 1) && f.crushMix > 0) ? 'OFF' : f.crushBits < 16 ? Math.round(f.crushBits) + '-BIT' : '÷' + Math.round(f.crushDown)),
        reset: { crushBits: 16, crushDown: 1, crushMix: 1 },
        controls: [
            presets([
                ['OFF', () => ({ crushBits: 16, crushDown: 1 })],
                ['8-BIT', () => ({ crushBits: 8, crushDown: 4, crushMix: 1 })],
                ['GAMEBOY', () => ({ crushBits: 4, crushDown: 8, crushMix: 1 })],
                ['CRUNCH', () => ({ crushBits: 6, crushDown: 1, crushMix: 0.7 })],
            ]),
            // the phone's slider runs "more crushed" to the right: 17 − bits
            slider('crushBits', 'BITS', 1, 16, 16, (v) => (v >= 16 ? 'OFF' : Math.round(v) + ' BIT'), { step: 1, invert: 17 }),
            slider('crushDown', 'DOWNSAMPLE', 1, 40, 1, (v) => (v <= 1 ? 'OFF' : '÷' + Math.round(v)), { step: 1 }),
            slider('crushMix', 'MIX', 0, 1, 1, pct),
        ],
    },
    {
        id: 'earrape', label: 'EARRAPE', group: 'DIRT', sub: 'maximum loudness, clipped hard — careful',
        active: (f) => f.earrape > 0, readout: (f) => (f.earrape > 0 ? pct(f.earrape) : 'OFF'),
        reset: { earrape: 0 },
        controls: [slider('earrape', 'AMOUNT', 0, 1, 0, pct)],
    },
    {
        id: 'lofi', label: 'LO-FI', group: 'DIRT', sub: 'wow, flutter, crackle',
        active: (f) => f.lofi > 0, readout: (f) => (f.lofi > 0 ? pct(f.lofi) : 'OFF'),
        reset: { lofi: 0 },
        controls: [slider('lofi', 'AMOUNT', 0, 1, 0, pct)],
    },
    {
        id: 'chorus', label: 'CHORUS', group: 'MOTION', sub: 'thick, doubled shimmer',
        active: (f) => f.chorusMix > 0, readout: (f) => (f.chorusMix > 0 ? pct(f.chorusMix) : 'OFF'),
        reset: { chorusMix: 0, chorusRate: 0.8, chorusDepth: 0.5 },
        controls: [
            slider('chorusMix', 'MIX', 0, 1, 0, pct),
            slider('chorusRate', 'SPEED', 0.1, 3, 0.8, (v) => v.toFixed(2) + ' Hz'),
            slider('chorusDepth', 'DEPTH', 0, 1, 0.5, pct),
        ],
    },
    {
        id: 'flanger', label: 'FLANGER', group: 'MOTION', sub: 'jet-plane sweep',
        active: (f) => f.flangerMix > 0, readout: (f) => (f.flangerMix > 0 ? pct(f.flangerMix) : 'OFF'),
        reset: { flangerMix: 0, flangerRate: 0.25, flangerDepth: 0.6, flangerFeedback: 0.5 },
        controls: [
            slider('flangerMix', 'MIX', 0, 1, 0, pct),
            slider('flangerRate', 'SPEED', 0.05, 2, 0.25, (v) => v.toFixed(2) + ' Hz'),
            slider('flangerDepth', 'DEPTH', 0, 1, 0.6, pct),
            slider('flangerFeedback', 'FEEDBACK', -0.95, 0.95, 0.5, (v) => signed(v * 100, 0) + '%'),
        ],
    },
    {
        id: 'phaser', label: 'PHASER', group: 'MOTION', sub: 'swirling notches',
        active: (f) => f.phaserMix > 0, readout: (f) => (f.phaserMix > 0 ? pct(f.phaserMix) : 'OFF'),
        reset: { phaserMix: 0, phaserRate: 0.4, phaserDepth: 0.7, phaserFeedback: 0.4 },
        controls: [
            slider('phaserMix', 'MIX', 0, 1, 0, pct),
            slider('phaserRate', 'SPEED', 0.05, 4, 0.4, (v) => v.toFixed(2) + ' Hz'),
            slider('phaserDepth', 'DEPTH', 0, 1, 0.7, pct),
            slider('phaserFeedback', 'FEEDBACK', 0, 0.9, 0.4, pct),
        ],
    },
    {
        id: 'tremolo', label: 'TREMOLO', group: 'MOTION', sub: 'volume pulsing',
        active: (f) => f.tremoloDepth > 0, readout: (f) => (f.tremoloDepth > 0 ? pct(f.tremoloDepth) : 'OFF'),
        reset: { tremoloDepth: 0, tremoloRate: 5 },
        controls: [
            slider('tremoloDepth', 'DEPTH', 0, 1, 0, pct),
            slider('tremoloRate', 'SPEED', 0.5, 16, 5, (v) => v.toFixed(1) + ' Hz'),
        ],
    },
    {
        id: 'orbit', label: '8D', group: 'MOTION', sub: 'the sound circles your head — use headphones',
        active: (f) => f.orbit > 0, readout: (f) => (f.orbit > 0 ? f.orbit.toFixed(2) + ' Hz' : 'OFF'),
        reset: { orbit: 0 },
        controls: [
            presets([['OFF', () => ({ orbit: 0 })], ['SLOW', () => ({ orbit: 0.08 })], ['MEDIUM', () => ({ orbit: 0.15 })], ['FAST', () => ({ orbit: 0.3 })]]),
            slider('orbit', 'SPEED', 0, 0.5, 0, (v) => (v <= 0 ? 'OFF' : v.toFixed(2) + ' Hz'), { snapZero: 0.01 }),
        ],
    },
    {
        id: 'reverb', label: 'REVERB', group: 'SPACE', sub: 'rooms, halls and the slowed + reverb sound',
        active: (f) => f.reverbMix > 0, readout: (f) => (f.reverbMix > 0 ? pct(f.reverbMix) : 'OFF'),
        reset: { reverbMix: 0, reverbSize: 0.6, reverbDamp: 0.45, reverbPre: 18, reverbLowCut: 120 },
        controls: [
            presets([
                ['OFF', () => ({ reverbMix: 0 }), (f) => f.reverbMix === 0],
                ...ROOMS.map(([n, size, damp, pre, lowCut]) => [
                    n,
                    (f) => ({ reverbSize: size, reverbDamp: damp, reverbPre: pre, reverbLowCut: lowCut, reverbMix: f.reverbMix === 0 ? 0.3 : f.reverbMix }),
                    (f) => f.reverbMix > 0 && Math.abs(f.reverbSize - size) < 0.01 && Math.abs(f.reverbDamp - damp) < 0.01,
                ]),
            ]),
            slider('reverbMix', 'MIX', 0, 1, 0, pct),
            slider('reverbSize', 'SIZE', 0, 1, 0.6, (v) => rt60(v).toFixed(1) + ' s'),
            slider('reverbDamp', 'DAMP', 0, 1, 0.45, pct),
            slider('reverbPre', 'PRE-DELAY', 0, 150, 18, (v) => Math.round(v) + ' ms', { step: 1 }),
            log('reverbLowCut', 'LOW CUT', 20, 600, 120, (v) => hz(v) + ' Hz'),
        ],
    },
    {
        id: 'echo', label: 'ECHO', group: 'SPACE', sub: 'repeats that trail off',
        active: (f) => f.echoMix > 0, readout: (f) => (f.echoMix > 0 ? Math.round(f.echoTime) + ' ms' : 'OFF'),
        reset: { echoMix: 0, echoTime: 350, echoFeedback: 0.35, echoTone: 0.6, echoPingPong: false },
        controls: [
            presets([
                ['OFF', () => ({ echoMix: 0 })],
                ['SLAPBACK', () => ({ echoMix: 0.3, echoTime: 95, echoFeedback: 0.12, echoTone: 0.7, echoPingPong: false })],
                ['DOUBLE', () => ({ echoMix: 0.3, echoTime: 250, echoFeedback: 0.35, echoTone: 0.6, echoPingPong: true })],
                ['DUB', () => ({ echoMix: 0.4, echoTime: 420, echoFeedback: 0.62, echoTone: 0.3, echoPingPong: false })],
                ['CANYON', () => ({ echoMix: 0.35, echoTime: 820, echoFeedback: 0.5, echoTone: 0.45, echoPingPong: true })],
            ]),
            slider('echoMix', 'MIX', 0, 1, 0, pct),
            slider('echoTime', 'TIME', 20, 1500, 350, (v) => Math.round(v) + ' ms', { step: 1 }),
            slider('echoFeedback', 'FEEDBACK', 0, 0.95, 0.35, pct),
            slider('echoTone', 'TONE', 0, 1, 0.6, pct),
            toggle('echoPingPong', 'PING-PONG', 'bounces left and right'),
        ],
    },
    {
        id: 'width', label: 'WIDTH', group: 'SPACE', sub: 'mono to extra wide',
        active: (f) => f.width !== 1, readout: (f) => pct(f.width),
        reset: { width: 1 },
        controls: [slider('width', 'WIDTH', 0, 2, 1, pct)],
    },
    {
        id: 'karaoke', label: 'KARAOKE', group: 'SPACE', sub: 'pulls the centred vocal down',
        active: (f) => f.karaoke > 0, readout: (f) => (f.karaoke > 0 ? pct(f.karaoke) : 'OFF'),
        reset: { karaoke: 0 },
        controls: [slider('karaoke', 'AMOUNT', 0, 1, 0, pct)],
    },
];
