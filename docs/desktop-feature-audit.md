# Desktop feature audit — Wearbuddy 1.0.21

Compared the installed WorkBuddy 5.13.2 desktop product, its main services and
extension manifests with the watch implementation. This is a capability audit,
not a claim that every desktop feature is available on the watch.

| Desktop capability | Watch implementation | Verification / limit |
| --- | --- | --- |
| Phone authentication, security UI | Stateful native form, official WebView challenge, finalize, accounts check | Real SMS/challenge/token-rotation flow requires account test |
| Credential storage / logout | Keystore-encrypted cookies and tokens, migration, refresh, account isolation | Oppo migration/logout tests passed |
| Cloud conversation history, text, attachments, stop, retry | Existing ACP conversation UI, revised loading/composer | Device composer and scroll regression tests |
| Paired computers | Desktop-only picker, online state and remote-access flag, device-scoped conversation lists | Real authenticated device list loaded on Oppo; computer ACP history failed in real-device testing; history/reply requires the separate peer transport |
| Models / workspace / artifacts | Existing model picker, directory browsing and Download saves | Existing protocol tests; full-screen HTML preview revised |
| Sharing conversations | Server prepare/confirm workflow and share-link manager, revoke link | Official route/payload analysis; full WeChat rendering unverified; non-image artifact upload not implemented |
| Scheduled tasks | List/create/edit/run/enable/disable/delete, per-task and all-run history | Verified desktop schema; timezone and edit-preservation tests; task execution requires account test |
| Skills | Installed-skill controls and new marketplace browsing/search/install | Verified desktop market/install routes; account installation unverified |
| Plugins and experts | Existing plugin market, installed-plugin controls and expert catalog | Account/server availability applies |
| Agents / connectors / contacts / spaces / Tencent Docs | Existing native cloud modules | Not all editor/write workflows are implemented |
| Buddy / growth / travel / badges / streak / credits | Existing modules plus travel reward action and direct menu access | Server eligibility applies |
| Notifications | Message list, unread count and read controls | Endpoint aligned with desktop message center |
| Local code editor, terminals, Git/branch editing | No native watch implementation | Desktop services are required; not equivalent to cloud conversation controls |
| Full desktop peer transport / remote desktop | Not implemented | Separate authorized desktop streaming/peer protocol needed |
| Agent mailbox, community publishing, Ardot/Miora editors, IM channel configuration | Not implemented | Separate desktop extensions; not exposed as nonfunctional watch buttons |
| Projects/team task boards, full document/space editing, agent creation | Not fully implemented | Broader schema and permission workflows needed |

Local extracted source stays under ignored `build/protocol/` and is not distributed.
Only interoperability findings and original watch code are committed.
