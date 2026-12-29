<p align="center">
  <a href="https://github.com/usedataplot/dataplot-java">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="https://raw.githubusercontent.com/usedataplot/dataplot-java/main/.github/assets/logo-on-dark.png">
      <img alt="DataPlot" src="https://raw.githubusercontent.com/usedataplot/dataplot-java/main/.github/assets/logo-on-light.png" width="260">
    </picture>
  </a>
</p>

<h1 align="center">DataPlot for Java</h1>

<p align="center">Record what happens in your backend, such as payments and jobs.<br>For Spring and anything else on the JVM. For Android there is <a href="https://github.com/usedataplot/dataplot-kotlin">Kotlin</a>.</p>

<p align="center">
  <a href="https://github.com/usedataplot/dataplot-java/actions/workflows/ci.yml"><img alt="Tests" src="https://img.shields.io/github/actions/workflow/status/usedataplot/dataplot-java/ci.yml?branch=main&style=flat-square&label=tests&labelColor=1f2937"></a>
  <a href="https://github.com/usedataplot/dataplot-java"><img alt="No dependencies" src="https://img.shields.io/badge/dependencies-0-5e6ad2?style=flat-square&labelColor=1f2937"></a>
  <a href="https://github.com/usedataplot/dataplot-java/blob/main/LICENSE"><img alt="MIT license" src="https://img.shields.io/badge/license-MIT-5e6ad2?style=flat-square&labelColor=1f2937"></a>
</p>

> **Early days.** DataPlot is in development and not open to everybody yet. Until 1.0, a new minor version
> may change the API. The [changelog](https://github.com/usedataplot/dataplot-java/blob/main/CHANGELOG.md) says what to do then.

- **Made for many people at once.** Every event says who it is about, so requests never mix.
- **Out of the way.** Events are sent in batches in the background, and nothing throws.
- **Reliable.** Failed requests are retried, and events are never counted twice.
- **No dependencies.** Needs Java 11 or later.

## Install

It comes from GitHub, through [JitPack](https://jitpack.io). With Gradle:

```kotlin
repositories {
    mavenCentral()
    maven("https://jitpack.io")
}

dependencies {
    implementation("com.github.usedataplot:dataplot-java:v0.1.1")
}
```

With Maven:

```xml
<repositories>
  <repository>
    <id>jitpack.io</id>
    <url>https://jitpack.io</url>
  </repository>
</repositories>

<dependency>
  <groupId>com.github.usedataplot</groupId>
  <artifactId>dataplot-java</artifactId>
  <version>v0.1.1</version>
</dependency>
```

## Quick start

The key and the host are on the setup page of your project.

```java
import io.github.usedataplot.server.DataPlot;
import java.util.Map;

DataPlot.initialize(System.getenv("DATAPLOT_KEY"), "https://…");

DataPlot.person("user_123").track("invoice_paid", Map.of("amount", 49));

// Or the last events are lost when the program ends
Runtime.getRuntime().addShutdownHook(new Thread(DataPlot::shutdown));
```

There is a [small server](https://github.com/usedataplot/dataplot-java/blob/main/example/Shop.java) to try it in.

## Who did it

A server works for many people at once, so every event says who it is about.

```java
Person who = DataPlot.person(Who.user(userId)
    .ip(request.getRemoteAddr())
    .userAgent(request.getHeader("User-Agent")));

who.track(Event.named("Checkout completed").description("The payment went through"));
```

`ip` and `userAgent` are the person's, not your server's. DataPlot reads the country, browser and system from
them, and stores the address itself only if the project's data policy says so.

**Consent is yours to check here.** A server cannot ask anybody, so track only what you may.
Somebody whose country is not known gets the project's rules for Europe.

## Methods

| Method | Does |
|---|---|
| `person(userId)`, `person(who)` | Who the next events are about |
| `.track(event, properties)` | Records an event. Or with a name: `.track(Event.named("…"))` |
| `.identify(userId, traits)` | Says more about them |
| `.group(groupId, traits)` | Puts them in a group |
| `.reset()` | Forgets who they are, to use the object for somebody else |
| `flush()` | Sends everything waiting now, and waits for it |
| `shutdown()` | Sends what is left and stops |
| `configure(options)`, `debug(on)` | Changes options, or logs what the SDK does |

`new DataPlotClient(options)` gives a client of your own, with the same methods.

## Options

`new DataPlotOptions(apiKey, host).flushAt(50)`, for `initialize` or `configure`.

| Option | Default |  |
|---|---|---|
| `apiKey` | required | A project's write key. It can only send events |
| `host` | required | The address events are sent to. The setup page in DataPlot shows yours |
| `blocked` | none | Properties with these names never leave your server, at any depth |
| `context` |  | Sent with every event, such as `app_version` |
| `flushAt` | `20` | Send once this many events are waiting (at most 500) |
| `flushInterval` | 5 seconds | Send waiting events after this long |
| `maxQueueSize` | `1000` | Most events kept while offline; the oldest are dropped first |
| `timeout` | 10 seconds | Give up on a request after this long and retry it |
| `debug` | `false` | Log what the SDK does |

## How it sends

- Sends batches of up to 500 events to `POST {host}/v1/events`.
- Retries `5xx`, `408`, `429` (after `Retry-After`) and network errors with exponential backoff and jitter,
  keeping each event's `event_id` so the server can deduplicate. `413` splits the batch, `401` stops
  sending until `configure` gives a new key, `402` drops the batch and pauses for five minutes, and
  other `4xx` drop it.
- Waiting events are only in memory. Sending happens on one daemon thread.

## Other platforms

There are SDKs for [browsers](https://github.com/usedataplot/dataplot-web),
[Node.js](https://github.com/usedataplot/dataplot-server),
[Python](https://github.com/usedataplot/dataplot-python),
[Go](https://github.com/usedataplot/dataplot-go), [PHP](https://github.com/usedataplot/dataplot-php),
[Ruby](https://github.com/usedataplot/dataplot-ruby),
[.NET](https://github.com/usedataplot/dataplot-dotnet), [React
Native](https://github.com/usedataplot/dataplot-react-native),
[Swift](https://github.com/usedataplot/dataplot-swift),
[Kotlin](https://github.com/usedataplot/dataplot-kotlin),
[Flutter](https://github.com/usedataplot/dataplot-flutter),
[Unity](https://github.com/usedataplot/dataplot-unity) and [Unreal
Engine](https://github.com/usedataplot/dataplot-unreal) too.

## Help and contributing

Found a bug, or missing something? [Open an issue](https://github.com/usedataplot/dataplot-java/issues).
Pull requests are welcome: [how to contribute](https://github.com/usedataplot/dataplot-java/blob/main/CONTRIBUTING.md).
What changed in each version is in the [changelog](https://github.com/usedataplot/dataplot-java/blob/main/CHANGELOG.md).

## License

[MIT](https://github.com/usedataplot/dataplot-java/blob/main/LICENSE)
