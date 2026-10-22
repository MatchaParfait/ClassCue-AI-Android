# Agent Instructions

Before working in this repository, read `Agent.md` and
`docs/android-development.md` in full. For study-package changes, also read
`docs/study-share-v1.md` and `tests/fixtures/README.md`.

This is an independent Android project. Reviewed Windows components, pure
logic, styles, assets and tests may be migrated one way into this repository.
Migrated files become Android-owned copies and must be adapted and tested
locally. Do not modify the Windows repository, import source across repository
boundaries, or read its files during builds, tests or runtime. Preserve source
provenance and licenses. The approved stack is React 18.3.1, TypeScript, Vite,
Capacitor 8.5.3, Kotlin, Room and DataStore (Android 14+).
