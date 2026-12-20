#!/usr/bin/env sh
# Validate the shipped packs against docs/schemas/. Needs Node (npx); the validator is pinned.
set -eu

cd "$(dirname "$0")/.."

AJV="ajv-cli@5.0.0"
schemas=docs/schemas
packs=android/app/src/main/assets/packs

validate() {
    npx --yes "$AJV" validate --spec=draft7 --strict=true --strict-required=false --all-errors \
        -s "$schemas/$1" -r "$schemas/hook-action.schema.json" -d "$2"
}

validate action-catalog.schema.json "$packs/hooks/actions.json"
validate device-pack.schema.json "$packs/devices/*.json"
validate emulator-pack.schema.json "$packs/emulators/*.json"
