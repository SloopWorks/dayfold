# Android SWIP diagnostics

The `debug` build of `com.sloopworks.dayfold.dev` has a local inspector.
`SwipInspectorGlue` requires the debuggable flag, exact build type and app ID,
and a generated dev source with `LOCAL_ONLY`, no endpoint, discovery or crash
vendor. A missing gate leaves the store's independent bug recorder available.

The SDK starts OFF, uses memory and forces a no-op transport. Dayfold denies
every consent scope before enabling the anonymous-safe event view. A count
event in the inspector followed by a consent drop is expected. The sink
removes account and session IDs and retains only counts for screen views.
Neither the current nor the previous screen enters the inspector. The
recorder and lifecycle observer use one route policy that folds search,
calendar and smart settings into their entry surfaces.

Sign-out, expiry and direct account replacement turn collection OFF during
the transition, clear the ring and invalidate pending writes. A successful
sign-in or restore reopens only the local anonymous tier. The composed
middleware test covers these transitions with the SDK lifecycle tracker.
The error probe is local and the crash button deliberately
terminates the app. No automatic crash hook, recovery of prior analytics
queues or background upload is installed. Older local queues are left
untouched. The separately reviewed report lane stays on device. The API has
a separate deployment and reporting policy.

## Refresh generated types

The combined schema Dayfold AAR includes production source keys even when
a staging factory is called. Keep it off the debug classpath. Use SWIP core
0.1.12, DebugDrawer core and SWIP adapter 0.1.1, SWIP debug 0.1.1, and the
pinned Drawer checkout for Redux and the release no-op. The host enables
core-library desugaring as required by the SDK's AAR metadata.

From a SWIP checkout with the Android local exporter, point `DAYFOLD` at
this checkout. The commands read the committed product manifest and schemas.

```sh
out="$DAYFOLD/apps/swip-wiring/src/commonMain/kotlin/works/sloop/swip/schema/dayfold"
pnpm swip schema check
pnpm swip schema android-local --product dayfold --out "$out" --check
```

When the check reports drift, export into an empty temporary directory
without `--check`, compare all five Kotlin files with the committed tree
and review the replacement. The generated dev label is local provenance.
The exporter registers no service and needs no vendor credentials. Do not
hand-edit these files or include the generated production module alongside them.

## Verify

Use JDK 17, the pinned submodule and the normal package read configuration.
The CI job uses a compile-only Firebase stub and synthetic vendor canaries.
For source-only compatibility checks, `-PswipSourcePath=/path/to/sdk-kmp`
includes the matching SDK checkout in Dayfold and the Drawer. Record which
versions were substituted. A composite build does not verify publication.

```sh
(cd apps && ./gradlew --max-workers=2 :swip-wiring:desktopTest :androidApp:testDebugUnitTest :androidApp:assembleDebug :androidApp:bundleRelease)
python3 scripts/test_swip_artifacts.py
python3 scripts/check_swip_artifacts.py
bash scripts/check-debugdrawer-release.sh
```

The artifact gate checks decompressed entries, requires the local dev key
in debug DEX, rejects production keys and vendor canaries, and checks
release DEX for SWIP. The synthetic transport spy checks that even a forced
grant cannot reach an injected transport. This verifies local behavior
without a device or real reports.

## Operator boundary

[INB-32](../backlog/operator-inbox.md) tracks proposed ADRs 0054–0057 and
0059–0060. Keep remote client delivery disabled pending a decision on
cohort, consent, a distinct nonproduction destination and the disposition
of previously persisted data. If the local checks fail, disable the inspector
and investigate the generated inputs. A return to production factories in
debug violates SWIP invariant 33.
