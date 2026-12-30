# Contributing

Bug reports, ideas and pull requests are welcome.

1. For anything bigger than a small fix, open an issue first so we can agree on the approach.
2. Fork the repository and create a branch from `main`.
3. Follow [DESIGN.md](DESIGN.md) for the look and [PRODUCT.md](PRODUCT.md) for the wording. Text in the app is plain English with no technical terms.
4. Add a test when you change logic. Engine tests live in `rust/tests`, screen tests in `app/src/test`.
5. Run `cargo test --workspace --manifest-path rust/Cargo.toml` and `./gradlew :app:testDebugUnitTest :app:assembleDebug` before opening a pull request.

By contributing you agree that your work is released under the [GPL-3.0 licence](LICENSE).
