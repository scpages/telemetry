# SCTelemetry - Star Citizen Telemetry
In its alpha 5.0 release, the video game Star Citizen introduced a telemetry endpoint exposed via gRPC. This endpoint lets you access internal game data and use it in your own external tools and devices. This repository contains two tools that help you make use of this endpoint.

## SCTelemetry - Integrator
Integrator is a native, lightweight Windows application that connects directly to the game's telemetry endpoint.  
It collects the data, enriches it, and converts it into a usable, easily readable JSON format.

Once the data is polished, you can:
- forward it to any tool of your choice via HTTP (the Integrator sends the data as HTTP requests),
- start the HTTP server built into the Integrator and let your devices read the data (the Integrator acts as the server and other tools simply read from it),
- or both.

Examples of tools you could use with the Integrator:
- GameGlass
- TouchPortal
- Stream Deck
- ...

To download this tool, just choose latest relase and download single exe file - https://github.com/scpages/telemetry/releases 

![The Integrator's status window](docs/integrator.png)

## SCTelemetry - WebApp
WebApp is a Java (Jakarta Servlet) web application deployed on Tomcat 10, with two main parts: an API and a UI.
### API
The WebApp provides API endpoints that let you publish telemetry data from the game.  
It also includes a collaboration/grouping feature: once configured, multiple game instances (multiple players) can publish their telemetry data into a single group, making it all accessible and readable from one place by anyone in that group.  
Another feature is history, which gives you the data you need to build graphs.  
To prevent leaking information to other players, both reading and publishing are protected by tokens.
### UI
The WebApp is a full-featured website whose main purpose is to manage the groups, access, and sources of the telemetry data.  
It supports login via Discord.

The WebApp stores its configuration and user data locally in a JSON file (`data.json`), so no database system is required.  
All telemetry data and history are stored in memory only.

### Building
```
cd java
mvn clean package -DskipTests
```
The WAR is produced at `java/sctelemetry-app/target/sctelemetry.war`.

### Configuration
The app reads configuration from these sources (first match wins):
1. External properties file: `/etc/tomcat10/sctelemetry/sctelemetry.properties`
2. Environment variables
3. Bundled defaults (`sctelemetry.properties` in the WAR)
4. Hardcoded fallback

Required properties for production:
```properties
base.url=https://sctelemetry.dodoslav.eu
session.secret=<random 64-char hex string>
discord.client.id=<Discord OAuth app client ID>
discord.client.secret=<Discord OAuth app client secret>
sentry.dsn=<Bugsink/Sentry DSN>
sentry.environment=production
```

Error reporting uses the Sentry Java SDK, which is **not** bundled in the WAR. Tomcat must provide
`sentry.jar` to the web app through the shared-libs resource (`/var/lib/tomcat10/shared-libs/sentry.jar`
mounted at `/WEB-INF/lib`, managed by Rex). Without the jar the app still starts, with Sentry disabled.

### Deployment (production on AS2)
The app is deployed at `sctelemetry.dodoslav.eu`, proxied via Apache + Cloudflare.

**Deploy a new version:**
1. Merge to `main`, tag `vX.Y.Z`, create a GitHub release with `sctelemetry.war` attached
2. Trigger Jenkins job `Star Citizen/Build Tomcat app - SC-Telemetry` — it downloads the WAR from the latest release and deploys to Tomcat

**Infrastructure (one-time setup):**
Tomcat on AS2 runs with `ProtectSystem=strict`, which makes the filesystem read-only. The app needs a writable directory for `data.json`. This was set up once via Rex Debug (`dodoslavn/host_setup`, branch `sctelemetry-data-dir`):
- Directory: `/var/lib/tomcat10/sctelemetry-data/` (tomcat:tomcat, 0750)
- systemd drop-in: `/etc/systemd/system/tomcat10.service.d/sctelemetry-data.conf` adds `ReadWritePaths=/var/lib/tomcat10/sctelemetry-data`

If lost (e.g. OS reinstall), re-run: Jenkins → `Rex/Rex Debug` with `Host=AS2`, `Branch=sctelemetry-data-dir`.

#### Sources
![Sources](docs/webapp_sources.png)

#### Groups
![Groups](docs/webapp_groups.png)

## SCTelemetry - Touch Portal plugin
A small, zero-dependency Touch Portal plugin — **JSON Fetcher over HTTP** — that polls
an HTTP endpoint (such as the Integrator's built-in server), extracts any values from
the JSON by path, and exposes each as a live Touch Portal state you can put on a button.
It is a generic JSON-over-HTTP reader, not Star Citizen specific.

Download `JsonHttpFetcher.tpp` from the [latest release](https://github.com/scpages/telemetry/releases)
and import it via **Settings → Import plug-in…**. Setup and configuration details are in
[`TouchPortal/README.md`](TouchPortal/README.md).

## How to enable telemetry in Star Citizen
Create new or add content into file, located where you game is installed (not the launcher) ```StarCitizen\<channel>\user.cfg``` this 3 lines:
```
grpc.client.server.enabled = 1  
grpc.client.server.port = 50051  
server.game.telemetry.enabled = 1
```

