# Chat and Agent

Chat reads and sends human messages. Agent works with agent sessions inside Pocket Office Core. Both retain native Pocket Office controls, compact 36dp chrome, visible keyboard focus, touch targets, text enlargement and the existing shared unread caret behavior.

## Packages and ownership

| Component | Owner | Responsibilities |
| --- | --- | --- |
| `nl.tader.pocketoffice.chat` | `app` + `chat` | Human conversation discovery, history, threads/reactions when supported, local drafts/cursors, outbox, read state and foreground refresh |
| `nl.tader.pocketoffice` | Launcher/Core + `agent` | Agent sessions/drafts, runs, streaming, approvals/questions, unread observations and global context popup |
| Core | `network` | Encrypted Office device credentials, Office/live network primitives; also used by Email |
| Both APKs | `handoff` | Versioned typed human-chat IPC contract; no credential transfer |
| Both APKs | `conversation` source set + toolkit | Statically compiled presentation/navigation primitives; no shared storage or runtime executable code |

The Agent library remains in this repository alongside the shared contracts. It is not a separate APK, so a new repository is unnecessary. The human application requires no Rust/JNI/NDK build. Core never depends on the human Chat library in its production runtime; legacy native fixtures may depend on it only in the instrumentation APK.

Chat starts with a new sandbox. It does not import old Core history, drafts, cursors, outbox or read state. Existing Core records remain untouched and its old human outbox is not started. Server-provided human history loads normally. Agent storage and Office/native binding remain in Core.

## Screens and flows

Chat opens to searchable human conversations. All, Unread and Read filters preserve selection/search/reading position; browsing does not acknowledge messages. Ctrl+K focuses discovery; compact windows open a detail view with Back, while wide windows support list/detail. Conversation actions retain the source's supported thread/reaction behavior. The composer preserves new drafts and cursor positions. Queued, uncertain and failed messages remain distinct; uncertain sends are not blindly repeated. A dequeued send retains its immutable queued binding through IPC. A durable sending reservation is written before IPC; after process loss it becomes uncertain and is excluded from automatic dispatch. Later queued operations remain eligible. HTTP failure after write admission remains uncertain; definitive rejection requires a receipt or a refusal before write admission.

The first screen offers **Connect Chat through Pocket Office Core**. Setup explains fresh storage and asks Core for explicit approval. Missing/old Core, a different publisher, denied setup, lost processes and unavailable servers retain a recovery route through Chat setup. Cached readable content remains available.

Agent uses the same list/detail pattern with session titles and source context, search, unread output and separate attention states. Session controls expose actual capabilities. User/assistant messages, partial output, run lifecycle, approvals/questions and read navigation retain their existing behavior. The Core global popup retains accessibility/overlay hosting, explicit screen/document capture and document-edit confirmation. It does not require the human Chat package.

Unread Up hides only when the authoritative oldest-unread top edge is visible. Down hides at the actual latest bottom; Up then occupies Down's anchor. Both shortcuts remain available; hidden controls leave touch/focus/accessibility navigation. Approvals remain separate from unread output, and unknown state is never represented as a precise count.

### Screen and flow map

| Surface | Entry and navigation | Recovery and state |
| --- | --- | --- |
| Chat setup | Connect through Core → review displayed server → Connect or Disconnect | Missing/old Core → compatible Core releases; unconfigured Core → Core server setup; denied/revoked access → persistent setup action |
| Chat list | Search, integration, All/Unread/Read, Recent/Name → conversation | Returning retains query, filter, highlighted row and reading position; Ctrl+K explicitly starts discovery |
| Chat detail | Human history → supported thread/reaction; draft → queued/accepted/uncertain/refused | Back dismisses IME first, then returns to list; uncertain sends retain their operation identity |
| Agent list | Provider-qualified sessions; separate unread and attention → session | Missing capabilities stay disabled; unknown unread stays unknown; activity dates require authoritative timestamps |
| Agent session | History/stream → send/cancel, approval/question when supported | Unsupported selection suspends dispatch and retains the prior session draft; session list return preserves navigation |
| Global popup | Existing global shortcut → explicit context selection/capture → same qualified Agent session | Draft shared with full Agent; screenshot capture and document edits remain explicit; capability checks apply to recovery too |

These are working product guidelines. The 36dp chrome remains compact; approval actions have at least 48dp effective height. Device keyboard, enlarged-text and accessibility verification must cover both the list/detail window sizes and transient states before rollout.

## Human broker protocol 1

Minimum Core support is the signature-protected `nl.tader.pocketoffice.human-chat` provider and `HUMAN_CHAT` permission, protocol 1. Both packages must be signed by the same trusted publisher. Chat verifies the Core package, exported provider permission and signature. Core independently validates the caller UID, exact Chat package, signature and permission, plus explicit user setup approval. A same-signed sibling package is insufficient.

The IPC surface accepts typed operations: bootstrap, human source/conversation discovery, opening a human target, bounded history, send, reactions, visible human interest and human source state. It accepts no arbitrary URL, HTTP method, device token, Office sync operation, provider command or agent action. Source, conversation and recent message/thread targets are checked against authenticated server data before dispatch. Requests and replies are bounded. Core requires backend capability `humanChatBrokerProtocol=1`, scoped paginated human lookups and conditional dataset/generation headers. Generic mixed directories are never materialized by broker preflight. Final operations also carry an expected human source and connection; changed configuration is refused before entering any provider branch. Live source state checks the same dataset conditions. Unknown upstream fields are projected out of IPC replies. Consent binds the displayed server; revocation and credential changes fence queued writes at network admission. Setup returns an opaque binding and verified dataset identity, not credentials. A changed dataset or restore generation blocks rebinding. Reapproving changed credentials for the same verified dataset retains the new local draft/history while blocking sends queued under the previous binding. Authoritative store binding commits before its preferences cache, so interrupted setup can be retried. Token decrypting and provider authentication stay inside Core/server.

Protocol 1 currently validates thread/reaction targets against recent authoritative history; a target outside that window is explicitly refused. Human read markers/collections are local to the new app; the broad Office sync endpoint is not exposed. Full scoped server enrollment can replace the broker only after an actual supported authentication contract exists. The current backend exposes a global device token rather than scoped Chat enrollment.

The one-time Core transition installs this broker and removes the old human sync lifecycle. Subsequent compatible Chat versions can be installed/updated while Core stays fixed. Missing Chat is represented by Core's external Chat launcher entry and the System App store. No signing-key rotation, package sharing, raw SQLite sharing, dynamic code or production rollout is part of the split.

## Provider contract

`AgentProviderRegistry` maps an explicit transport identity to an adapter, with no default fallback. `AgentSessionIdentity` qualifies provider/source/session IDs. Store source scopes and session bindings keep equal opaque remote IDs separate across providers. Capabilities cover discovery/history, send, cancel, events/streaming, receipts, approvals/questions, unread and context. Normalized envelopes use stable session/run/message identities and explicit lifecycle/stream state. The existing own-server Hermes protocol implements the first adapter; a synthetic read-only adapter exercises namespacing and unsupported features in tests.

Adapters own wire route construction and execution. UI/orchestration use typed queries and capability checks. Context capture/edit integration is a separate optional extension. A future real provider requires official API discovery, explicit account/data authorization, identity mapping, delivery/reconciliation semantics and security review. No live second-provider connection is advertised or implemented.

## Build and release

Clone `pocket-office-toolkit` beside this repository at the revision in `.github/components.json`. JDK 17, Android SDK 36 and the checked-in wrapper build `:app:assembleDebug`. No Core/native sibling is needed for this standalone application. Tests cover the separated human/Agent/network/IPC modules.

The local `human-chat.yml` workflow builds an APK on every branch and pull request. Release Please invokes the same workflow for tagged releases. A release must have all four existing Android publisher signing secrets, using the same publisher key as Core; missing signing is an explicit failure, never an unsigned app presented as installable. The finished release APK certificate digest is checked against the established Core publisher before upload. Source changes do not provision keys, widen catalog credentials, merge or publish releases.

CI artifacts include the APK, checksums and a commit-only dependency manifest. Core/Email integration must pin the reviewed component commits together. The catalog can honestly show unavailable/no-release/permission states until rollout provisioning and an actual release occur.


An adapter can report unread identities only when it can establish a complete observation. The monitor records stable `message:` and `control:` identities and treats an unavailable observation as unknown. A failed refresh preserves the last successful observation. Session IDs, unread checkpoints and drafts are scoped to their provider and source. Existing Hermes scopes retain their original storage keys.

The Core context popup selects an adapter extension by provider and source. That extension owns context capture admission, session recovery, context sends, receipts and proposals. Core retains local capture, user confirmation and document-edit validation. After a context session is bound, the popup and full Agent read and write the same session draft. The popup uses a local draft before admission, and moves any retained popup draft into an empty shared slot at first open. Admission receipt recovery can clear the revision that was sent while preserving later edits.
