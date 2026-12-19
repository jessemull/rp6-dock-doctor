## Summary

What changed and why?

## Test plan

- [ ] `./scripts/check-input-mirror-sync.sh` (if native or assets changed)
- [ ] `./android/gradlew -p android test`
- [ ] `./android/gradlew -p android lint` (if UI or AndroidManifest changed)
- [ ] `./scripts/device-check.sh all` on a Retroid Pocket 6 debug build (if privileged paths, daemon, or supervisor behaviour changed)

## Notes

Link related issues. Call out any behaviour change users should know about.