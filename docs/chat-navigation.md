# Chat navigation

The navigation work is delivered in three increments. Keep the existing Pocket Office theme, local drafts and authoritative read-state behavior throughout.

1. **Find and open conversations.** Search-first Ctrl+K, Ctrl+Shift+K for unread conversations, visible All/Unread/Attention/Read filters with conversation counts, stable keyboard selection through snapshot refreshes, and Next unread by keyboard or touch. Count filtering stays in memory; unread aggregation remains on its existing worker. Unknown read status, manually marked unread and agent attention are separate states.
2. **Consistent switching.** Apply shared navigation behavior to the sidebar and source picker while retaining source scope. Improve conversation/source hierarchy, reveal the active tab, use comfortable touch targets, and verify compact versus landscape layouts and text scaling. Preserve drafts and thread state while navigating.
3. **Reading landmarks.** First unread, a divider and Jump to latest. Capture a trustworthy boundary before changing read state; show a clear loading/recovery path when the boundary is outside loaded history. Validate threads, incoming pages, metadata refresh, forced unread and agent-specific read semantics before enabling this behavior.

## First increment

- **Ctrl+K** opens All conversations, clears old search/integration restrictions and focuses search. Type a title or source, use arrows to select, Enter to open and Esc to return to the conversation.
- **Ctrl+Shift+K** opens the same navigator filtered to Unread.
- **Ctrl+Shift+U** opens the next known unread conversation in directory order, including unopened conversations, wrapping at the end. It skips the current conversation and attention-only or unknown states. A session with both unread output and a pending approval appears in both Unread and Attention. The navigator has a matching Next unread touch button.
- **Ctrl+Tab / Ctrl+Shift+Tab** retain their existing open-tab order.
- Filter counts describe conversations within the current search and integration scope, rather than total unread messages. Attention is separate from Unread. Read excludes unknown status.
- Background badge updates preserve the highlighted conversation by ID while it still matches the filters. An empty result cannot be opened with Enter.

Later increments are planned separately. They do not form part of the first navigation change, and no new suite release is implied by implementing this increment.

## Consistent switching

The second increment shares title/source rows, read filters, selection identities and search-key behavior between the sidebar, overview and local source picker. Source inventories that create or discover remote sessions retain their provider-specific paging actions; already cached human and agent conversations use the shared navigator.

- Names appear above the opaque integration/profile label. A solid side marker identifies the current conversation; an outline identifies the keyboard target. Mixed unread output and agent attention show both exclamation and unread indicators; unknown read status has a question mark.
- The sidebar reuses visible rows and keeps its search field while badges change. Search and arrows filter published in-memory state. Open tabs on the left stay available outside the chosen collection; the collection applies to pinned/recent conversations.
- The active top tab scrolls into view when switching conversations or returning to top tabs. Badge-only updates retain the existing scroller and manual browse position.
- Wide workspaces retain the sidebar. Compact workspaces use the Chats/Back path so conversation content has room. Rows, read filters and navigation controls have a 48 dp minimum touch height; Chat's top bar requests the same minimum from the toolkit, whose default stays 36 dp for existing apps.
- At short/narrow sizes integration and sort settings remain available under Filters. At enlarged text sizes a narrow read-filter bar uses a native dropdown with the same states and counts.
- Human thread/reply selection is retained per conversation alongside its draft and cursor. Returning to, or selecting, the current chat does not silently leave its thread.
- The source picker preserves source-ID scope and searches the combined title/source label. A refresh evaluates each matching state once; closed pickers do no refresh work.

The local source picker uses the same rows and keys in a keyboard-aware search window. The software keyboard's Done action opens the highlighted result, and full-screen IME extraction is disabled for search fields. In very short typing viewports the picker temporarily hides its header/filters and source captions to leave a complete result touch target; the full source remains in the accessible label and returns when the keyboard closes. Source-ID scope is unchanged while typing.

In the compact overview, opening the software keyboard temporarily focuses the conversation content by hiding the workspace top bar and command rail when needed. Closing search restores them without changing saved chrome preferences. Empty results show a recovery message and cannot be opened. Filters and keyboard viewport listeners are released when the overview leaves the window.

## First unread and latest

`Ctrl+U` (First unread) returns to the unread boundary captured before this
workspace acknowledges the conversation. `Ctrl+End` (Jump to latest) resumes
following incoming messages. Both actions are also native buttons above the
composer. The unread divider is inserted immediately before the identified
message and is hidden during a text search. Selecting a navigator row with the
arrow keys does not open or acknowledge it.

Human chat uses the existing local, conversation-wide `through` timestamp and
its strict `created > through` predicate. This is the app's read checkpoint,
not a claim about a messaging service's remote read receipts. A visit retains
its pre-acknowledgement checkpoint through incoming messages, metadata sync and
scope switches; a changed external checkpoint replaces it. Threads inherit an
existing conversation visit boundary, then keep their own draft, cursor, scroll
and follow state. Viewing a thread does not advance the conversation-wide
checkpoint, because that would acknowledge messages outside the thread.

A cached last page alone cannot establish the first unread message. Fetched
history must reach the checkpoint or exhaust the provider's history, and the
candidate identity must be present in that verified history. First unread can
load one older page at a time; it reports loading, retry or unavailable history
and jumps when the boundary is found. If a newer page no longer overlaps the
previous fetched range, coverage starts over. Missing or restricted provider
history can prevent a precise boundary. A manual unread mark has no message
identity and displays an explanation instead of a divider. An explicit Jump to
latest can resume normal acknowledgement after a manual unread mark.

Agent navigation captures the unread monitor's pending assistant response IDs
before acknowledgement. Questions and approvals remain independent attention
items and are never substituted for a response boundary. Every captured pending
response must be located in the native history pages before the earliest one is
named; missing IDs remain outside available history. Older/Newer page offsets
and native row order determine the destination. Offset paging is provider
controlled: if a response disappears or is not returned, the client cannot
reconstruct its position. The monitor baselines pre-existing responses on its
first observation, so it cannot infer unread activity from before that baseline.

Navigation evidence is scoped by server credentials, dataset generation, source,
conversation and thread (and by the agent source's full profile binding).
Unverified or restored datasets expose no message boundary and cannot be
automatically acknowledged. Drafts remain available during loading and errors.
No new dependency or persisted read-state format is introduced.

History retries preserve the failed request's direction and cursor or offset.
Agent page selection changes only after the requested page succeeds; canceled
requests release their loading state and can be retried after returning to the
app. Programmatic list layout does not resume following after First unread.
Both composers keep the conversation visible instead of entering Android's
fullscreen landscape text editor. Explicit navigation dismisses the software
keyboard while preserving the draft and cursor.

When a software keyboard leaves a very short window, Chat prioritizes the
composer and temporarily folds away the tab/sidebar chrome and navigation bar.
Dismiss the keyboard to use the touch navigation buttons; Ctrl+U and Ctrl+End
remain available while typing and dismiss the keyboard when invoked.
