# Formson benchmarks

JMH-style benchmarks of Formson with [SMH](https://github.com/WojciechMazur/scala-microbench-harness), through Deder's
`microbench` plugin. The same sources run on three platforms:

- `jvm`: the JVM;
- `js`: Scala.js, fully linked, on Node.js;
- `native`: Scala Native, a full LTO release build, multithreaded.

Inputs are in memory, so the benchmarks measure CPU cost only. Every benchmark reports average time in ns/op.

## Running

From the repository root, with `<platform>` one of `jvm`, `js` or `native`:

```sh
deder exec -m benchmarks-<platform>-3.9.0 -t microbenchList
deder exec -m benchmarks-<platform>-3.9.0 -t microbenchRun -- -f 1 -wi 4 -i 4 -w 1s -r 1s
```

The results below use these settings. Arguments after `--` are JMH options on every platform:
a regex to select benchmarks (`FormsonBenchmark`), `-p shape=flat,nested_dot` to select cases, and
`-rf json -rff results.json` to save the results.

## Benchmarks

| Benchmark | Measures | Cases |
| --- | --- | --- |
| `FormsonBenchmark` | Reading decoded form data into a case class (`parse`), and writing it back (`write`). | `flat` and `flat_large` (two numbers), `nested_dot` and `nested_bracket` (`p.size`, `p[size]`), `indexed` (`a[1]`, `a[0]`), `repeated` (`a[]` twice) |
| `FormsonFeaturesBenchmark` | The same, for the derivation features. | `sum_type` (picked by `@type`), `map` (`Map[String, String]`), `flatten`, `delimited` (`tags=a,b,c`), `other` (unknown keys collected), `empty_default` (`page=` uses the default) |
| `FormsonErrorBenchmark` | Failed parses, up to the `ParsingException` (`parse`) or the `Left` (`parseEither`). | `invalid` (two bad numbers), `missing` (no keys), `repeated` (two values for a single value) |
| `FormDataDecodeBenchmark` | Decoding a raw URL-encoded body into form data (`decode`). | The body |
| `FormDataEncodeBenchmark` | Encoding a named tuple to a URL-encoded body (`encode`). | The text value |

## Results

Apple M1 Pro, JDK 21.0.13, Node.js 22.23, Scala Native 0.5.13, the settings above, ns/op:

| Benchmark | Case | JVM | JS | Native |
| --- | --- | ---: | ---: | ---: |
| `FormsonBenchmark.parse` | `flat` | 74 | 251 | 176 |
|  | `flat_large` | 71 | 303 | 209 |
|  | `nested_dot` | 430 | 1,773 | 959 |
|  | `nested_bracket` | 466 | 1,788 | 973 |
|  | `indexed` | 290 | 960 | 642 |
|  | `repeated` | 137 | 668 | 425 |
| `FormsonBenchmark.write` | `flat` | 67 | 478 | 221 |
|  | `flat_large` | 79 | 465 | 244 |
|  | `nested_dot` | 198 | 667 | 418 |
|  | `nested_bracket` | 194 | 683 | 416 |
|  | `indexed` | 82 | 502 | 290 |
|  | `repeated` | 81 | 504 | 289 |
| `FormsonFeaturesBenchmark.parse` | `sum_type` | 91 | 324 | 278 |
|  | `map` | 572 | 1,818 | 1,147 |
|  | `flatten` | 115 | 367 | 290 |
|  | `delimited` | 221 | 425 | 426 |
|  | `other` | 269 | 1,167 | 718 |
|  | `empty_default` | 60 | 194 | 163 |
| `FormsonFeaturesBenchmark.write` | `sum_type` | 137 | 709 | 303 |
|  | `map` | 205 | 880 | 569 |
|  | `flatten` | 146 | 669 | 311 |
|  | `delimited` | 190 | 850 | 388 |
|  | `other` | 204 | 948 | 467 |
|  | `empty_default` | 63 | 480 | 218 |
| `FormsonErrorBenchmark.parse` | `invalid` | 204 | 5,779 | 49,510 |
|  | `missing` | 112 | 5,233 | 48,972 |
|  | `repeated` | 154 | 5,345 | 49,372 |
| `FormsonErrorBenchmark.parseEither` | `invalid` | 126 | 590 | 564 |
|  | `missing` | 48 | 287 | 173 |
|  | `repeated` | 81 | 366 | 403 |
| `FormDataDecodeBenchmark.decode` | `a=13&b=42` | 95 | 423 | 206 |
|  | `a=hello%20world&b=x%2By` | 150 | 449 | 289 |
|  | `a=caf%C3%A9&b=two+words` | 139 | 445 | 296 |
|  | `a=1&a=2&b=3` | 119 | 422 | 260 |
|  | `a=&b=` | 83 | 339 | 199 |
| `FormDataEncodeBenchmark.encode` | `scala` | 180 | 843 | 427 |
|  | `hello world` | 199 | 842 | 459 |
|  | `café au lait` | 224 | 915 | 481 |
|  | `a&b=c/d?e` | 213 | 885 | 485 |
|  | `😀😀` | 224 | 877 | 519 |

## Comparing commits

`compare` benchmarks a base commit (in a temporary git worktree) and then the working tree, one after the other on this
machine, and prints the difference. The platform defaults to `jvm`; the base commit must have a benchmark module for
it. Arguments after the platform are passed to `microbenchRun`; without any, every benchmark runs with SMH's own
defaults, which take longer.

```sh
scala-cli scripts/bench.scala -- compare main
scala-cli scripts/bench.scala -- compare main --platform native 'FormsonBenchmark'
scala-cli scripts/bench.scala -- diff BASE.json HEAD.json
scala-cli scripts/bench.scala -- strip RAW.json OUT.json
```

A row is flagged with `!` when its time changes by more than 5% and the error intervals don't overlap. Raw JSON results
contain local paths, so `strip` them before committing one.

## Writing benchmarks

- Every source in `src/` must compile on all three platforms.
- Benchmark methods return a concrete type (`AnyRef`, not `Any`), and benchmark classes are top-level and not
  `private`.
- SMH has no profilers (`-prof`).
