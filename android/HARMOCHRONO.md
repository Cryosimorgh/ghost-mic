# Experimental HarmoChrono isolation

Android app-only CPU streaming integration adapted from [HarmoChrono](https://github.com/vovanphuc/HarmoChrono/tree/b2ef6a98e0115055b6eba9e98d025c60a1f8c579), Apache-2.0. ONNX Runtime is MIT licensed. RNNoise remains the default.

Download the official Base INT8 (recommended first) or Pro INT8 model_int8.onnx from https://huggingface.co/VoVanPhuc/HarmoChrono. Upstream weights are CC BY-NC-SA-4.0; no weights are redistributed. Review https://github.com/vovanphuc/HarmoChrono/blob/main/WEIGHTS_LICENSE.md before use. Stop capture, select Isolation engine > Import HarmoChrono INT8 model, then start. Inference runs offline. Switch back to RNNoise while stopped. Load or inference failures stop capture rather than silently bypassing isolation.

Not certified for release: verify Base/Pro numerical parity against upstream with identical audio, profile sustained p50/p95/p99 frame times, overruns, memory and thermal throttling on real hardware, inspect 16 KB library alignment, and verify routing, recording, mute, monitor and model import failures. Algorithmic latency is 52.67 ms for the official 2-lookahead model, excluding device buffering. Rooted system microphone effect and Windows are unchanged. Stock Android microphone sharing restrictions remain.
