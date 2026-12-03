# Security

## Reporting a vulnerability

Please report security issues privately through GitHub's
[private vulnerability reporting](https://github.com/aruntheegreat/ourverse/security/advisories/new)
instead of opening an issue or a pull request.

Include what you found, how to reproduce it, and which version you tested.
You can expect an acknowledgement within a week. Please give us a reasonable
time to ship a fix before disclosing it publicly.

## Supported versions

Only the latest released version is supported. Update through
Settings → Check for updates, or from the
[releases page](https://github.com/aruntheegreat/ourverse/releases).

## What lives in this repository

The Firebase configuration (`app/google-services.json`, the web client's
config in `hosting/app/index.html`) and the OAuth client in `stats.sh` are
client-side identifiers, not secrets — they are visible to anyone who uses the
app. Access to data is enforced by `firestore.rules`, which is deployed
separately from the app (`deploy-rules.sh`).

The release signing key is **not** in this repository. `keystore/debug.keystore`
is the public Android debug key and must never sign a release; see
`keystore/README.md`.

## Changing the rules

`firestore.rules` decides who can read and write every document, so run the
emulator tests before deploying:

```
npm ci
npm run test:rules
./deploy-rules.sh
```
