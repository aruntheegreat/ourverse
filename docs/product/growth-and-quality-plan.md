# OurVerse: product, growth, and release plan

Reviewed December 3, 2026. This is a code and source-based assessment, not a claim that all flows have been tested on real accounts. Changes in the workspace are local; nothing has been deployed by this review.

## Product decision

Lead with **“A little closer, every day.”** Start with couples who spend meaningful time apart and want an easy daily connection. This audience is a hypothesis to test with interviews and usage, not an established customer segment.

The app has enough features for a first product. Its strongest starting loop is: invite your partner → both share a mood or answer the daily question → see each other’s response → return for the next small moment. Chat, photos, memories, voice letters, rituals, and countdowns support this loop. Four equal navigation destinations currently make the core value harder to discover.

Paired’s official FAQ describes a daily activity habit and a subscription shared by a couple. That validates an existing category, not demand for OurVerse specifically. Differentiate through lightweight affection and shared memories rather than adding a larger question catalog alone. Source: [Paired FAQ](https://www.paired.com/frequently-asked-questions).

## Changes implemented in this pass

- Replaced the download-only landing page with responsive product positioning, an illustrative preview, real feature explanations, three setup steps, and platform/install FAQs. No fake reviews, customer counts, or encryption claims.
- Unified Android download destinations with the release script’s repository and made the landing page read the release manifest with a GitHub-only URL check and a static fallback. Public asset availability still needs verification.
- Fixed Android invite sharing to send the Android/web landing page rather than an unverified Play listing. Added complete-code validation, locale-independent normalization, and secure code generation.
- Made onboarding follow the app theme and respect screen insets. Removed “free, always” promises and features absent from this checkout.
- Preserved the saved pairing when a database listener fails; Android offers retry and the web explains recovery. A transient error no longer writes an unpair operation.
- Scoped home ViewModels to the couple and stopped repeated tab switching from accumulating tab history. Ping now selects the Us tab.
- Re-triggered update checks after welcome/sign-in/changelog state changes.
- Added daily-answer saving/error feedback and duplicate-submit protection; reset the draft when the question changes and refresh the UTC day while Us is open. Added countdown/event error handling and released recording/playback resources when leaving Us.
- Expanded Android account deletion to current feature collections, ritual logs, and call candidates. Reauthentication occurs before shared-data deletion. Ritual deletion now removes its logs before the parent.
- Released web listeners and heartbeat on sign-out, including daily/mood/memory listeners.
- Removed obsolete Note model tests: the production Note class, widget, and wallpaper code no longer exist in this checkout. Kept current message, pairing, and daily-question tests; added a device-language regression test for invite normalization.

## Follow-up: everyday reliability

The follow-up smoothness pass stabilizes Compose database flows and collects them with the screen lifecycle, so typing, recording timers, and other recompositions do not repeatedly restart subscriptions. Chat text, reply/edit context, and pending photo/voice sends now live in the account-and-couple-scoped ViewModel. Writes retain their drafts on failure; voice drafts have retry/discard controls. History pagination reads the latest visible list, begins after the live message window, and no longer drags readers to the newest message on each arrival.

Large photos decode at a sampled size before resizing, temporary bitmaps are recycled, camera results survive activity recreation, and camera cache files are cleaned up. Voice recording/playback releases resources on failures and when backgrounded; oversized recordings are rejected rather than truncated into broken MP4 files. Song metadata connections close reliably and playback errors are visible.

Ritual creation, voice captions, and capsule creation await success before dismissing their forms and guard repeated submission. Ritual detail preserves failed completion notes and reports failed deletion/toggle operations. Ritual completion updates the streak and its history in one Firestore transaction, with duplicate-day protection and longest-streak updates. UTC date helpers are thread-safe and handle invalid and pre-epoch dates. Eight new date/streak regression tests bring the combined unit-test suite to 36 passing tests at the time of the build check. The final combined workspace passed `testDebugUnitTest`, `assembleDebug`, and `lintDebug` with the temporary Build Tools 37 override. Lint has no errors; existing warnings remain, including dependency/target-SDK and native-library alignment findings. Device checks remain pending: ADB reported no connected Android device or emulator.

## Remaining release blockers and risks

| Priority | Evidence in this checkout | Required follow-up |
| --- | --- | --- |
| P0 | Firestore rules have concurrent uncommitted edits. User-profile read authorization trusts a matching user-controlled `coupleId`; message validation uses a request-path position that needs emulator verification. | Add Firebase emulator tests for outsider reads, forged couple links, spoofed message senders, two simultaneous joins, full couples, and former members. Review the final rules together with both clients before any public launch. |
| P0 | Couple creation writes couple, invite, and user documents separately. Failure can leave partial records. | Move creation to an atomic operation with compatible `getAfter` rules or an authenticated server endpoint. Test interruption and retries. |
| P0 | A deleted or revoked pairing now stays preserved on listener failure. Retry alone cannot resolve a truly deleted couple. | Add explicit recovery that verifies server state and lets the user choose a fresh space, with a clear warning. Never infer deletion from a generic connection failure. |
| P0 | Account cleanup is a client-side sequence; it can be interrupted, live partners can still write, and historic orphaned ritual parents cannot be enumerated by this client. | Add an authenticated, resumable server deletion job; block writes once deletion begins; recursively erase orphaned descendants; test cancellation, recent-login failure, and partial failures. Current changes cover reachable data in the known schema, not a proof of total historic erasure. |
| P0 | Release builds use the debug signing configuration; app targets API 34. | Establish a private production upload key and Play App Signing, then migrate target SDK and test behavior changes. The current Play requirements page requires API 36 for new phone app submissions/updates. Do not blindly bump it without migrating foreground services and media projection. [Official requirements](https://developer.android.com/google/play/requirements/target-sdk). |
| P0 | Sign-in text names Terms and Privacy Policy without links; no policy or web deletion request page is in hosting. | Publish accurate policies with owner/contact, data categories, subprocessors, retention, deletion, and support. Add in-app links and the external account-deletion request flow required for Play distribution. Owner details must be real. [Account deletion requirements](https://support.google.com/googleplay/android-developer/answer/13327111). |
| P1 | Foreground listener service handles notification delivery; permission is requested at launch; Android/web parity is partial. | Test app killed, reboot, denied permission, battery restrictions, and offline reconnect. Migrate to authenticated server-driven FCM before scaling. Request notification permission after explaining partner messages. [Android guidance](https://developer.android.com/develop/ui/compose/notifications/notification-permission). |
| P1 | Photos and audio are Base64 in Firestore; presence writes every minute; shared public TURN relay credentials appear in the call implementation. | Budget database reads/writes and relay use, move media to access-controlled object storage, use pagination, throttle presence, and issue short-lived TURN credentials. Verify airplane mode, cellular networks, NAT, and both call directions on real devices. |
| P1 | Some UI operations swallow failures; daily mutual reveal is enforced in the UI, and daily question data uses a shared document. | Audit every mutation and decide whether reveal must be enforced on the server. Do not market UI concealment as a privacy boundary. |
| P1 | README describes removed notes/widgets/wallpaper; native/web functionality differs. | Reconcile product documentation, store copy, and screenshots against the final built app. |

Firestore does not delete subcollections automatically when their parent is deleted: [Firebase deletion documentation](https://firebase.google.com/docs/firestore/manage-data/delete-data). Firestore also has daily free quotas and document-size limits, so “no custom server” is not a scaling plan: [official quotas](https://firebase.google.com/docs/firestore/quotas).

## First 30 days: prove couples return

1. Recruit 20–30 consenting couples from the intended segment. Observe installation, invitation, joining, and the first shared question on two devices. Ask what they would miss if the app disappeared. Record failures and interview notes without private message content.
2. Make Us the first destination for new couples only after validating that choice. Show one clear next action: share a mood or answer today’s question. Make chat and memories one tap away. Do not add another top-level tab.
3. Offer a gentle seven-day connection starter: a simple prompt, a voice letter, a memory, and a countdown. Let users skip and pause. Celebrate connection without guilt over missed days.
4. Instrument a minimal, documented funnel: landing CTA → sign-in → invite created → paired → first action by both → week-one repeat. Events must exclude answers, messages, media, partner names, and invite codes. No analytics SDK was added in this pass.
5. Review results weekly by couple cohort. Define activation as both partners completing a shared action in the first 24 hours. Define week-one return as both performing an action during days 7–13. Track individual activity separately so one engaged partner does not hide a failed couple experience.

Working decision gates, not industry benchmarks: seek at least 60% invitation-to-pair completion and 40% week-one couple return in the recruited pilot, with at least 30 activated couples before treating percentages as directional. If they miss, investigate onboarding and usefulness before buying traffic. Small pilots do not establish product-market fit.

## Days 31–60: test distribution

- Create three product demos: “a voice letter before a big day,” “one question after a busy day,” and “counting down until we meet.” Use invented content and consented actors. Compare landing CTA rate and activated couples, not video views alone.
- Test distinct landing messages for long-distance partners and busy couples. Start with one page per hypothesis only when there is enough traffic to learn something.
- Try a small number of relevant creators and community partnerships. Get community permission before promotion. Cap each experiment’s budget and attribute new activated couples.
- Make invitations warm and reliable. Partner pairing is activation, not a viral referral to another couple. A later optional share card could show an approved countdown or a milestone with no account IDs, private answers, photos, or partner name by default.
- Interview churned couples and fix the top repeated reason before adding content or sending more notifications.

## Days 61–90: test willingness to pay

Keep basic connection, deletion, and access to existing memories available. Test optional curated connection packs, a weekly recap, and premium customization only after evidence of repeat use. A single purchase should cover both partners; make trial duration, renewal price, cancellation, and restoration clear.

A possible research price is **$49.99/year per couple**; this is an experiment, not a recommendation to ship billing immediately. Interview users, localize prices, and verify store rules before implementation. Paired’s FAQ currently lists $79.99/year per couple, which is a competitor reference rather than evidence that OurVerse can command that price. [Paired pricing](https://www.paired.com/frequently-asked-questions).

If “million-dollar app” means **$1 million gross annual subscription revenue**, $49.99/year requires about **20,005 paying couples**. At a hypothetical 5% active-couple conversion, that implies about **400,100 active couples**. These are scenario calculations, not forecasts; store fees, taxes, refunds, discounts, acquisition, infrastructure, and support reduce proceeds. Revenue is different from profit and valuation.

Do not optimize for a subscription start while ignoring renewal and actual continued use. RevenueCat’s report is useful background on subscription cohorts and retention definitions, not an OurVerse forecast: [State of Subscription Apps 2026](https://www.revenuecat.com/state-of-subscription-apps).

## Verification and handoff

The local Android environment lacks the AGP default Build Tools 35. Verification uses installed Build Tools 37 via a temporary Gradle init script, not a committed project setting. An isolated copy containing this pass’s Android changes against the original calling code built successfully and passed all 22 unit tests. The live workspace could not yet be verified as a whole because a concurrent calling/notification refactor was arriving during builds and had unresolved references. Those edits were preserved. The isolated build is validation of this pass, not a releasable build of the final combined workspace.

The landing page passed real Chromium viewport checks at 320, 390, 768, and 1440 pixels with no horizontal overflow. Both pages’ JavaScript syntax, HTML IDs, anchor targets, and Android strings XML were checked locally. A Node harness checked 1,000 generated invite codes, cleanup of seven listeners and heartbeat, and preservation of the pairing link after a listener error. See [the phone preview](landing-mobile.png).

Before releasing, exercise two real test accounts on Android–Android and Android–web: invite create/join, invalid/used/self code, offline retry, daily answers by both, midnight rollover, mood writes, memories, recording permission/cancellation, calls, sign-out/sign-in, account deletion, and partner recovery. Security rules and destructive deletion need isolated emulator data. No real user accounts or content should be used for those tests.
