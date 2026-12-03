#!/usr/bin/env bash
# Deploys the Firestore security rules and indexes to the production project.
# Run this after changing firestore.rules / firestore.indexes.json — the app
# release script (deploy-update.sh) does not touch them.
set -euo pipefail
cd "$(dirname "$0")"

# Pinned by package.json / package-lock.json: `npm ci` once, then this uses the
# local firebase-tools instead of whatever `npx -y` would download today.
npx --no-install firebase-tools deploy --only firestore:rules,firestore:indexes \
    --project ourverse-98c44
