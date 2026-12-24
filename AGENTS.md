# AGENTS.md

Formson (Sharaf form binding library) is used by [Sharaf](https://github.com/sake92/sharaf) but has no dependency on it.
It was extracted from the Sharaf monorepo, and keeps its git history and release tags (up to 0.24.0 it was released together with Sharaf).

## Build

This project uses **deder**, not sbt or mill. Config lives in `deder.pkl`.

```sh
brew install sake92/tap/deder               # once
deder exec -t compile                       # compile all modules
deder exec -t test                          # run all tests
deder exec -t test -m formson-jvm-test-3.9.0     # test one platform
deder exec -t runMvnApp fmt                 # format with scalafmt
deder exec -t publishLocal                  # publish locally for testing Sharaf against it
deder exec -t mimaReportBinaryIssues        # check binary compatibility against the last release (JVM, JS, Native)
deder exec -m bincompat-test -t test        # run code compiled against the last release with the current code
```

`deder.pkl` uses deder's `early-access` schema: the plugins (microbench, mima) don't load on older pinned versions.

## Layout

- Scala 3 only. Cross-built for JVM, Scala.js, Scala Native. No dependencies but scala-java-time (JS, Native) and scalajs-dom (JS).
- `formson/src/` shared sources, `formson/src-{jvm,js,native}/` platform-specific; tests in `formson/test/src` (+ `src-{jvm,js,native}`).
- `FormValue.File` holds a `FormFile`: `java.nio.file.Path` on JVM/Native, `org.scalajs.dom.File` on JS. `java.net.URL` support is JVM/Native only.
- Package `ba.sake.formson`.
- Tests use **munit** (`munit.FunSuite`).
- Scalafmt 3.7.15, max 120 chars per line.
- Derivation reads case class defaults from the generated `<init>$default$N` methods, so `-Yretain-trees` is not needed; don't reintroduce tree-based default lookups.
- **Keep binary and source compatibility with the last release.** Don't change or remove public signatures: adding a parameter, even one with a default, removes the old method from the bytecode. Add an overload instead and keep the old one as a `@deprecated` forwarder. New public settings go in final classes with a private constructor and `withX` methods, like `WriteOptions`, never in case classes, whose `apply`, `copy` and `unapply` change with every new field. See the [binary compatibility guide](https://github.com/jatcwang/binary-compatibility-guide). Inline derivation (`derives FormDataRW`) compiles calls to `private[formson]` members into users' code, so changing those can break binaries too, though MiMa won't flag every such case. `deder exec -m bincompat-test -t test` runs fixtures (`bincompat/fixtures`) compiled against the last release with the current code: when a signature used by derivation changes (`ProductRW`'s and `SumRW`'s constructors, `enumRW`), keep the old one as an overload.
- **When a change can't stay compatible, say so explicitly to the user before making it**: what breaks, why it can't be avoided, and what the MiMa output says. Never add a `ProblemFilter` to silence MiMa unless the user has approved that break; such breaks go under `## ⚠️ Breaking changes` in the release notes.
- Use `appended`/`prepended`, not `:+` / `+:`.
- Compiled with `-Yexplicit-nulls`: a nullable value is typed `T | Null`; prefer `Option` in public APIs and keep nulls to internal hot paths.
- Parsing returns `T | ParseFailure` internally and throws `ParsingException` only at the top (`parseFormData`), since exceptions are slow on Scala.js and Scala Native; exceptions have no stack trace.
- [Querson](https://github.com/sake92/querson) has the same design, for query strings: keep features, error messages and benchmarks in step with it.
- Tests write text-only form data as plain `Map[String, Seq[String]]`, converted by a given `Conversion` in `TestData.scala`; compare written data with `.texts`.

## Benchmarks

- SMH benchmarks in `benchmarks/src` (package `ba.sake.formson`), run with `deder exec -m benchmarks-jvm-3.9.0 -t microbenchRun -- ...` (or `benchmarks-js-3.9.0`, `benchmarks-native-3.9.0`); every source must compile on all three platforms.
- Compare against a base commit with `scala-cli scripts/bench.scala -- compare main [--platform jvm|js|native]`. See `benchmarks/README.md`.

## Release

- Tag-based: `./scripts/release.sh <version>` commits, tags and pushes; CI tests and publishes to Sonatype.
- Pushes to `main` publish snapshots.
- Bump `formsonPrevious` in `deder.pkl` after each release: it is the baseline of MiMa and bincompat-test.
- Never commit specs/plans.
