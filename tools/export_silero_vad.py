#!/usr/bin/env python3
"""Writes the voice detector's weights file, and the numbers its unit test compares with.

  pip download --no-deps silero-vad==6.3 && unzip silero_vad-6.3-py3-none-any.whl -d silero
  pip install numpy onnx onnxruntime
  python3 tools/export_silero_vad.py silero/silero_vad/data/silero_vad.onnx phone/src/translate/assets/silero_vad_16k.bin
  python3 tools/export_silero_vad.py silero/silero_vad/data/silero_vad.onnx --reference phone/src/test/resources/silero

Source: Silero VAD 6.3 (MIT, https://github.com/snakers4/silero-vad), the model file with the SHA-256
below. Any other file is refused. The same input always gives the same output file.

The file: "SVD1", the CRC32 of what follows, then little-endian 32-bit floats in the order SileroNet.kt
reads them. The weights are the original ones, only laid out for its loops: per filter tap and input,
the weights of all outputs. Left out are the 8 kHz model, the Fourier table (SileroNet.kt does an FFT)
and the taps of the last two filters that never touch data. The LSTM's two biases are added up.

The unit test's speech.wav is the first 6 s of John F. Kennedy's inaugural address (1961, a work of
the US government, public domain), 16 kHz mono, cut from samples/jfk.wav of github.com/ggml-org/whisper.cpp.
"""
import hashlib, os, struct, sys, wave, zlib
import numpy as np

SHA256 = "f6f4407b41e05e277e7f5cfd9b9ae957b1dfe763c6076a934734c0b448e09b31"

def weights(model):
    import onnx
    graph = onnx.load_model_from_string(model).graph
    choice = next(n for n in graph.node if n.op_type == "If")   # 16 kHz or 8 kHz
    branch = next(a.g for a in choice.attribute if a.name == "then_branch")
    w = {i.name.split("/", 1)[1]: onnx.numpy_helper.to_array(i) for i in branch.initializer}

    # SileroNet.kt replaces this table by an FFT with a Hann window: stop if it ever is anything else.
    n, k = np.arange(256), np.arange(129)[:, None]
    hann = 0.5 - 0.5 * np.cos(2 * np.pi * n / 256)
    table = np.concatenate([np.cos(2 * np.pi * k * n / 256) * hann, -np.sin(2 * np.pi * k * n / 256) * hann])
    assert np.abs(w["stft.forward_basis_buffer"][:, 0] - table).max() < 1e-6

    out = []
    # (outputs, inputs, taps) becomes (taps, inputs, outputs).
    for i, taps in enumerate([(0, 1, 2), (0, 1, 2), (1, 2), (1,)]):
        out += [w[f"encoder.{i}.reparam_conv.weight"].transpose(2, 1, 0)[list(taps)], w[f"encoder.{i}.reparam_conv.bias"]]
    out += [w["decoder.rnn.weight_ih"].T, w["decoder.rnn.weight_hh"].T, w["decoder.rnn.bias_ih"] + w["decoder.rnn.bias_hh"]]
    out += [w["decoder.decoder.2.weight"], w["decoder.decoder.2.bias"]]
    return b"".join(a.astype("<f4").tobytes() for a in out)

# The test signals. SileroNetTest.kt makes the same ones, so only the speech clip is stored. Whole
# numbers wherever possible, so that both languages get exactly the same samples (checked by CRC).
RATE = 16000

def clip16(v): return max(-32768, min(32767, v))

def noise(n, amp, seed):
    out = []
    for _ in range(n):
        seed = (seed * 1103515245 + 12345) & 0x7FFFFFFF
        out.append((((seed >> 15) - 32768) * amp) >> 15)
    return out

def tones():
    out = []
    for hz in (60, 110, 220, 440, 1000, 2500, 4000, 7900):
        out += [int(np.floor(np.sin(2 * np.pi * hz * i / RATE) * 9000 + 0.5)) for i in range(RATE)]
    return out

def vowels(n):
    """A buzz through three resonances that change every 180 ms, with gaps: vowel-like syllables."""
    formants = [(700, 1200, 2600), (300, 2300, 3000), (500, 900, 2400), (400, 2000, 2550), (350, 800, 2300)]
    out, phase, y1, y2 = [], 0, [0] * 3, [0] * 3
    for i in range(n):
        syllable = i // 2880
        at = i % 2880
        loud = 0 if syllable % 7 == 6 else min(at, 2880 - at, 700)
        phase += 100 + (syllable * 37) % 60 + at // 200
        pulse = 0
        if phase >= RATE: phase -= RATE; pulse = 6000
        total = 0
        for f, hz in enumerate(formants[syllable % 5]):
            c = int(np.floor(2 * 0.97 * np.cos(2 * np.pi * hz / RATE) * 16384 + 0.5))
            y = pulse + ((c * y1[f] - 15415 * y2[f]) >> 14)
            y2[f], y1[f] = y1[f], y
            total += y
        out.append(clip16((total * loud) // 700))
    return out

def extremes():
    s = 8000
    return ([32767] * s + [-32768] * s + [32767 if i % 2 else -32768 for i in range(s)] +
            [32767 if i // 80 % 2 else -32768 for i in range(s)] + [32767 if i % 4000 == 0 else 0 for i in range(s)] +
            [1 if i % 2 else 0 for i in range(s)] + noise(s, 32767, 5))

def signals(speech):
    quiet = [(a >> 3) + b for a, b in zip(speech, noise(len(speech), 900, 77))]
    s = {"silence": [0] * (3 * RATE), "noise": noise(3 * RATE, 300, 1) + noise(3 * RATE, 4000, 2) + noise(3 * RATE, 30000, 3),
         "tones": tones(), "vowels": vowels(12 * RATE), "extremes": extremes(), "speech": speech, "quiet speech in noise": quiet}
    # Several minutes in one go: the memory must not drift away from the original.
    s["long"] = sum((s[k] for k in ("speech", "noise", "vowels", "quiet speech in noise", "tones", "silence", "extremes")), []) * 3
    return s

def probabilities(model, samples):
    import onnxruntime as ort
    global session
    if "session" not in globals(): session = ort.InferenceSession(model, providers=["CPUExecutionProvider"])
    x = np.array(samples, np.float32) / 32768
    state, context, out = np.zeros((2, 1, 128), np.float32), np.zeros(64, np.float32), []
    for i in range(0, len(x) - 511, 512):
        chunk = np.concatenate([context, x[i:i + 512]])
        p, state = session.run(None, {"input": chunk[None], "state": state, "sr": np.array(16000, np.int64)})
        out.append(float(p[0, 0]))
        context = chunk[-64:]
    return out

def main():
    model = open(sys.argv[1], "rb").read()
    if hashlib.sha256(model).hexdigest() != SHA256: sys.exit(f"{sys.argv[1]} is not Silero VAD 6.3's silero_vad.onnx")
    if sys.argv[2] != "--reference":
        data = weights(model)
        open(sys.argv[2], "wb").write(b"SVD1" + struct.pack("<I", zlib.crc32(data)) + data)
        return
    folder = sys.argv[3]
    with wave.open(os.path.join(folder, "speech.wav")) as f:
        speech = np.frombuffer(f.readframes(f.getnframes()), "<i2").tolist()
    with open(os.path.join(folder, "reference.txt"), "w", newline="\n") as f:
        f.write("# Name, CRC32 of the samples, ONNX Runtime's answer for every 512 samples. See tools/export_silero_vad.py\n")
        for name, s in signals(speech).items():
            p = probabilities(model, s)
            f.write(f"{name}\t{zlib.crc32(np.array(s, '<i2').tobytes()):08x}\t{' '.join(f'{v:.6f}' for v in p)}\n")

if __name__ == "__main__": main()
