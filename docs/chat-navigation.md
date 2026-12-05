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
