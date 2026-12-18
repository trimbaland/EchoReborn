# Echo Reborn
A lightweight landscape Android smart display for Echo Show 5 (2nd generation, cronos).

## MVP
Native Android, API 30 compatible, 960×480 reference layout. Offline clock, named timers and local shopping list. Adaptive limestone morning, charcoal daytime, tobacco evening and near-black night. English/Spanish UI. No persistent animation. No credentials in source.

## Later integrations
Bilingual hands-free AI, shared shopping list, Home Assistant room controls, YouTube Music and synced lyrics. Validate authentication, microphone, speaker and wake-word support on real hardware. Never simulate a connected service as working.

## Hardware gate
Read-only fastboot devices/getvar product/getvar lk_build_desc first. Verify exact upstream unlock support and recovery procedure before any destructive command. No automatic flashing.

## Acceptance
Build debug APK in CI; test landscape on phone and target; measure RAM, CPU, frame timing; test timer persistence and theme transitions. Targets: <20 MB APK, <100 MB idle RAM, <2% idle CPU (unverified).
