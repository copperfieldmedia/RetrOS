# Contributing

Keep changes focused and preserve package boundaries. Run Gradle build, unit/Robolectric tests, lint and available Android instrumentation tests. Add regression tests for data loss, permission recovery, launch contracts, account handling and focus navigation. Do not add redundant tests for cosmetic constants.

Use original synthetic/homebrew fixtures with documented licences. Never commit credentials, ROM collections, BIOS, downloaded external APKs or proprietary artwork. Cite a primary source and tested version for every emulator launch contract. Mark hardware assumptions unknown until physically verified.

Changes to Room or theme schemas require explicit migrations after the first published schema. Keep stock Android functionality independent of privileged firmware adapters. Follow the critic acceptance rubric before proposing a release.
