# 0002: One Compose UI for Android and the PC

- **Status:** Accepted (Product Owner, 2026-12-22)
- **Date:** 2026-12-22
- **Feature:** project
- **Design doc:** none

## Context

The phone UI is in Kotlin with Jetpack Compose. The PC UI is in C++ with Dear ImGui. Every screen is
therefore written twice, which gets worse with each new tab.

## Options

| Option | For | Against |
|---|---|---|
| **Compose on both** (Compose Multiplatform) | Keeps the phone UI, its tests and the C++ engine | The PC app needs a Java runtime and its own JNI build; the ImGui app is replaced |
| Qt/QML on both | C++ everywhere | Rewrites the phone app; licensing; heavier |
| Dear ImGui on both | Already used on the PC | Rewrites the phone app; not made for touch or accessibility |
| Keep two UIs | No change now | Every screen written twice |

## Decision

UI code is written once, in Compose, and shared by both platforms. Signal processing stays in C++ behind
JNI. No new tool is added to the ImGui app, which stays until the Compose PC app can replace it.

## Consequences

- A migration comes first: shared Kotlin module, PC target, JNI library for Windows and Linux, packaging. The
  architect details it in its own ADR when the PO starts that work.
- Shared UI code must not use Android-only APIs.
- Still unknown: PC package size, and drawing speed of the live spectrum on the PC.
