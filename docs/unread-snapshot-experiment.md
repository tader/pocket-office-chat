# Asynchronous unread snapshot experiment

Unread badges use immutable snapshots published from a dedicated database reader. UI badge lookups perform no SQL and do not acquire the aggregate reader's monitor. Initial counts are unknown; a same-binding refresh retains the last published counts. Committed mutation revisions, in-flight writer fences, single-statement count/forced overlays, binding generations and lifecycle cancellation protect publication. A dirty scan schedules a trailing refresh. Authoritative read transitions remain separate, with deferred metadata-sync reads replayed only for their original still-visible conversation/thread/binding.

This experiment still runs the global aggregate on the worker. Incremental per-conversation maintenance, no-op receive suppression, virtualized history and broader refresh coalescing are separate follow-ups.

## Production readiness

The initial experiment is preserved at commit `52fcb7b`. The production integration adds a verified legacy migration after authenticated server capabilities and a read-only native dataset check confirm the existing dataset/generation. Ownership is stored atomically in Chat SQLite schema 10; history, drafts, outbox and read state are preserved. Unknown/different legacy datasets remain gated. Empty credential bindings are never automatically persisted. Physical Gemini timings, focused agent-tab write contention, live provider/SSE bursts and allocations remain unmeasured; the production test does not imply those measurements have been completed.

## Reproduction

Use a disposable emulator with no account configured. Apply `benchmarks/unread-profile.patch` to launcher commit `f25bed0` with its pinned siblings. Build a non-debuggable local release fixture with JDK 17, Android SDK 36, `-PcontextFixture -PchatProfile -PpocketVersionName=0.2.1 :suite:assembleRelease :suite:assembleReleaseAndroidTest`. Build the baseline with Chat `aebe793` and the initial prototype at `52fcb7b`. These reproduction artifacts and timing records describe that benchmark snapshot; the production integration adds migration safety checks. Preserve both app APKs and use the same new instrumentation APK for both. The runner supports both implementations, counterbalances switch order and checks expected conversation/message content at OnDraw. It refuses configured accounts or any target package other than the fixture. Cleanup rejects non-synthetic conversation IDs.

```sh
python3 benchmarks/compare-unread.py --serial emulator-5580 \
  --baseline-apk baseline.apk --prototype-apk prototype.apk \
  --test-apk fixture-test.apk --output comparison
```

Measurements use an Android 15/API 35 arm64 emulator, two virtual cores, 2 GiB RAM, SwiftShader, 1920×1080 landscape at 420 dpi, on an M1 Max host. Both variants run sequentially after build tools have stopped. Each scenario has 30 observations at 25×100 and 100×5,000 synthetic messages, each with a 160-character body. All measured local sends are checked in the durable outbox. Input dispatch, compositor presentation, network/provider time and instrumentation overhead calibration are excluded. Results are emulator evidence, not physical-device claims.

The initial draw may use a retained count while the asynchronous aggregate runs. The separate publication-delay measurement records convergence after incoming render/draw. Pooled FrameMetrics callbacks are diagnostic only. Cold workspace opening is measured once for setup and excluded from the comparison distributions. The repeated cases cover warm switching, switching after a committed empty receive invalidation, local send after invalidation, and a committed 50-message incoming page; this is not a simulation of 50 network events.

Final measured distributions are recorded in `benchmarks/unread-results.csv`. Median and nearest-rank p95 are used. Build/test validation and remaining limitations are described in the pull request.

## Results

Thirty repetitions per case; milliseconds, median / p95. The large store has 500,000 synthetic messages.

| Large-store scenario | Baseline | Prototype |
|---|---:|---:|
| Warm switch | 7.9 / 21.4 | 15.3 / 17.6 |
| Switch after invalidation | 167.8 / 179.4 | 14.8 / 27.1 |
| Local send after invalidation | 161.3 / 184.1 | 8.5 / 18.5 |
| Incoming 50-message page render/draw | 185.9 / 196.6 | 40.3 / 51.3 |
| Unread publication after incoming draw | 0.6 / 7.8 | 277.2 / 493.8 |

The main benefit appears after invalidation. Already-warm actions do not show a uniform improvement; the measured warm-switch median increased while its p95 decreased. At 2,500 messages the invalidated switch stayed approximately 9 ms and the send median changed from 13.4 to 12.0 ms. No blanket whole-app speedup is claimed. Background count convergence is deliberately slower than the first responsive frame. Raw timing observations are in `benchmarks/unread-samples.csv`; the setup-only workspace-open samples are excluded from repeated-case summaries.

The original benchmark snapshot passed 149 Chat unit tests on Robolectric API 27, including cache/publication races, forced unread, outgoing-only read predicates, orphan legacy data, detached work, live binding changes and deferred reads across another metadata sync. The non-debuggable release fixture and instrumentation builds pass. The measured sends retain their durable outbox entries. The production integration passes 169 Chat unit tests, 48 suite tests and 54 native tests. An isolated API35 emulator upgraded the published 0.2.1 package in place to 0.2.2, preserving schema9 history, draft, outbox and forced unread state while verifying the original native dataset and completing Office apply. A malformed Office response is rejected separately. Physical-device coverage remains open.
