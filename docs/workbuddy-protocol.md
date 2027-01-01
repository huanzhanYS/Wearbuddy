# WorkBuddy cloud compatibility notes

Inspected the publicly served [WorkBuddy web app](https://www.workbuddy.cn/app) on 2026-10-31.
The app referenced `main-WwHVMzJn.js` from asset build
`38e1cc7eb1640468090a4241355ae65ae569da48` on `static.workbuddy.cn`.
No authenticated account requests were used for this inspection.

- The model API preserves the `credits` display string, such as `x0.21`.
  Wearbuddy shows this string next to the model name, without guessing a multiplier.
- ACP uses an SSE GET with `Acp-Connection-Id` and optionally `acp-session-token`.
  JSON-RPC responses and notifications can also be returned on the POST response stream.
- Initialize with `protocolVersion: 1`; attach/load a session before prompting.
  The console conversation ID and the returned ACP `sessionId` can differ.
- Replay and live messages use `session/update` with `user_message_chunk`,
  `agent_message_chunk`, `agent_thought_chunk`, and tool progress updates.
  Read complete SSE frames, retain whitespace chunks, and keep full reply text.
- Completion is carried by the prompt RPC `stopReason`, `session/endTurn`,
  `state_update`, or `session_info_update` metadata (`codebuddy.ai/status`
  or nested `codebuddy.ai.status`). Historical completion and snapshot messages
  must not finish a new live turn.
- Artifact notifications use `_codebuddy.ai/artifact`, directly or inside
  `extNotification`, with `event`, `artifact`, and sometimes a separate download `url`.
- Use one loaded connection for replay and prompts. Opening another connection
  for every history refresh can detach live progress from the UI.

Validation: `:wear:testDebugUnitTest`, `:wear:assembleDebug`, and
`:wear:assembleRelease`; release upgrade and cold launch on WearRound33.
Real account cloud execution still requires a logged-in device for end-to-end validation.


## 1.0.8 compatibility update (2026-11-14)

Re-inspected the public WorkBuddy app, asset build
`91e8705fce7fb33abd9e02e26cd5e9d2e3247cfb` (`main-D4DaPwsz.js`).
The current artifact reader first resolves the conversation session and reads
`{e2bDataEndpoint}/files?path={decodedWorkspacePath}&username=user`, using
`X-Access-Token: {session.token}`. COS presigning is a fallback, not the primary
reader for sandbox workspace files. Workspace paths retain `/workspace/` and
are checked for traversal after decoding, including double encoded traversal.

The public client's ordinary ACP transport still opens an SSE GET before
initializing and loading the session. Wearbuddy now checks HTTP status and
content type before reading the connection header, disables cached handshake
responses, and makes up to three safe handshake attempts with renewed session
credentials. Prompt RPCs are not automatically replayed.

Account settings and cookie stores are bound to immutable profile IDs. Existing
single-account preferences remain in `wearbuddy` (legacy profile). Adding an
account uses a separate pending profile and does not activate it until login
succeeds. Old UI jobs and repository links are closed when switching accounts.
Preview cache keys include the conversation; saved files also use profile
subdirectories to avoid collisions between accounts.

The explicit in-app file picker replaces system document/image picker intents.
It uses official Wear Compose Material 3 components and returns selected files
through FileProvider. App artifact folders work without a document provider;
public watch storage requires the OS storage permission. On devices without
storage permission settings, the app folders remain available.

Validation: 24 JVM tests; four device tests on WearRound33 (API 33), covering
account credential isolation, pending-account behavior and the Add account
button, local file selection and FileProvider reads, and model picker scrolling.
Debug and signed release builds pass; APK signature verification passes.
No authenticated real-account cloud execution or artifact transfer was performed.

## Android APK artifact protocol correction (2026-11-15)

Source: user-supplied `D:/20498/WorkBuddy/base (1).apk`, SHA-256
`a131f3f3d5ae08c17c97b89e170db6e3d728c9f74ea77e637d6960a56ea91365`.
The Flutter `lib/arm64-v8a/libapp.so` contains the file gateway implementation.
Analyzed locally with [dae v0.1.17](https://github.com/ejfkdev/dae/releases/tag/v0.1.17).
The tool reports Dart 3.13.0 with an unverified SDK profile. Names are obfuscated;
the following findings use instruction addresses, pool strings and call chains,
rather than assuming the pseudocode restores original source.

This corrects the earlier web-client assumptions above for artifact downloads:

| Operation | Recovered behavior | libapp.so evidence |
| --- | --- | --- |
| Binary read | `GET {fileEndpoint}/files?path={encodeURIComponent(path)}` | closure `0x231095c`, path literal at `0x23109c8`, request builder call at `0x2310a24` |
| Text read | Same file route | closure `0x2330e28`, path literal at `0x2330e94` |
| Directory listing | `POST {fileEndpoint}/filesystem.Filesystem/ListDir` with a plain JSON body containing `path` and `depth: 1`; read response `entries` | procedure `0x257b974`, JSON media type and path at `0x257b9cc`–`0x257b9dc`, body fields at `0x257ba08`–`0x257ba30`, parser `0x165ae00` |
| Auth | `X-Access-Token` set from session token; no fixed username appended by the reader | request builder `0x2312b38`, token assignment call `0x2312da4` |
| Session aliases | `e2bDataEndpoint` / `sandboxDataLink`, `e2bEndpoint` / `sandboxLink` | parser `0x162ba64`, alias selection calls `0x162bd4c` and `0x162bda8` |
| Derived endpoint | Replace host port prefix with `49983-`, retaining sandbox ID and domain; upgrade HTTP to HTTPS | `0xdfdd18`, tagged integer `0x1867e` (= 49983), regex pool entries `0x30e20`, `0x30e28`, `0x30f60`, `0x30f68`; HTTPS normalization `0xdfdab8` |
| Sandbox paths | `/root/` and `/workspace/` are recognized | path classifier `0xd985b0`, literals `0xd985f8`, `0xd98610` |
| Session repair | File request builder can refresh the session when the file endpoint is absent | `0x2312bf4` -> `0x230fd10` |

Example derived file endpoint:
`https://8080-{sandboxId}.e2b.{region}.sandbox.cloudstudio.club/acp`
becomes `https://49983-{sandboxId}.e2b.{region}.sandbox.cloudstudio.club`.
AgentOS hosts in the recovered expressions also use `49983-` with
`ap-beijing`, `ap-shanghai`, `ap-guangzhou` or `ap-chongqing` and
`agentos-run.net` / `tencentags.com`.

The Wearbuddy correction accepts both path roots, resolves these endpoint
aliases, removes the injected username from reads, and refreshes the session
once after 401/403/404. It keeps COS presigning for object-storage attachments,
but does not submit a known sandbox path as an object key after a gateway error.
The bounded status retry is Wearbuddy recovery behavior, not a claim that the
official app uses precisely the same retry policy.

Directory browsing does not resend a successful empty JSON object using a
streaming media type. The client treats omitted `entries` in an empty response
object as an empty directory and accepts numeric and named file-type values.

Local analysis output and disassembly are under `build/apk-analysis/` (ignored
build artifacts). No extracted APK code or binaries are committed. No authenticated
cloud transfer was performed, so the exact cause of a particular account's 404
and sandbox expiration behavior still require device verification. WOA-specific
gateway rewriting/header logic also appears in the APK (`0xdfd3b0`, `0x2312eb8`);
that separate enterprise gateway flow has not been implemented here.


## 1.0.21 phone login and device selection

Inspected the public login frontend and the locally installed WorkBuddy 5.13.2
at the user's request. Local product source was inspected for interoperability;
no extracted implementation files, account credentials or signing keys are committed.

- Public login build `dd01b83b41ac705a4139f81c6bbf5b72301dce61` uses
  `/auth-v2/realms/copilot/signin/phone/login`, `phone/sms`, `phone/verify`,
  and `finalize`. The public client currently calls its state `session_state`
  and submits `phone` / `sms_code`; Wearbuddy also supports the requested
  `state_token` / `mobile` / `code` dialect when initialization returns that state.
- Finalization requests `response_type=token`. Local business credentials and
  cookies are encrypted with per-profile non-exportable Android Keystore AES-GCM keys.
  The real account is checked with `/console/accounts`; conversation-list failure
  cannot invalidate that account check.
- Desktop `cli/product.json` identifies auth prefix `/plugin`. Its token refresh
  route is `/v2/plugin/auth/token/refresh`, with `X-Refresh-Token` and
  `X-Auth-Refresh-Source: plugin`. An unauthenticated probe returned the expected
  missing-refresh-token error rather than a route-not-found response.
- `edge-sync/server/index.cjs`, `getOnlineDevices`: GET
  `/console/as/conversation-sync/devices/online`, read `data.devices`,
  `deviceId`, `displayName` / `deviceName`, `onlineFlag`, `remoteViewFlag`.
  Flag 2 disables remote viewing. Phone clients are filtered from the watch picker.
- `listConversations`: `/console/as/conversations/?type=local&deviceId=...`,
  with `ignoreEntId=true`. Cloud and selected-computer repositories are rebuilt
  independently so results from an old source do not populate a new source.
- Desktop ShareFacade: POST `/v2/as/tasks/share/prepare` with name/source/sourceId,
  then `/v2/as/tasks/share/confirm/{prepareId}` with name/conversationData/config.
  Confirmation supplies `shareUrl`. Failed preparation/confirmation does not
  silently fall back to a text summary. Non-image artifact upload is not implemented.

Validation: JVM tests and signed release compilation; real Oppo OPWW234 upgrade,
Keystore migration/logout tests (2 passed), and real authenticated device-list retrieval.
SMS challenge completion, token rotation, computer ACP history/prompt transport and
WeChat shared-link rendering remain unverified. Initial UI instrumentation was
interrupted by the watch sleeping; focused composer navigation rerun passed (1 test); logs remain in local build/validation.


Additional desktop parity fixes: `SchedulerService` uses `/v2/as/scheduler/tasks`
and `/v2/as/scheduler/my-tasks/logs` with `{success, data}` envelopes. Structured
watch schedules map to the official six-field cron schema and preserve the previous
agent model/connectors when editing. Desktop message center uses `/v2/msg-center/message`.
The skill market uses `/portal/operation-platform/market/skill/list`; installation
submits `items[{source:"market", asset_id, version}]` to `/v2/user-asset/skill/install`.
The desktop `PC_DEVICE_TYPES` set is exactly `local`, `pc`, `desktop`; other clients,
including phones and cloud instances, are excluded from the computer picker.
See `desktop-feature-audit.md` for capability limits and outstanding desktop extensions.

Final validation: 58 JVM tests passed. All five ConversationFlowTest cases plus two AccountIsolationTest cases passed on Oppo OPWW234 (7 instrumented tests). Signed release was upgraded and cold-started on that watch.

Real-device computer-history check: the cloud ACP/session path cannot replay desktop history. The watch now reports this explicitly and stops automatic retry for that source; creating a cloud conversation while a computer is selected is prevented. Desktop history/reply requires a separate peer transport and is not implemented.
