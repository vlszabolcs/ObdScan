# OBD Scan

An Android OBD-II scanner for ELM327 adapters, written in Kotlin and Jetpack Compose. It reads live data and fault codes, records trips with GPS, keeps a profile and a service schedule for each car, and has an AI mechanic that runs either on the phone (Gemma) or in the cloud (OpenRouter).

## Features

| Tab | What it does |
|---|---|
| **AI** | Chat about your car. Car data, trip summaries and photos (camera or gallery) can be attached. The model runs on the phone (Gemma via LiteRT-LM, nothing leaves the device) or in the cloud through OpenRouter (Claude and others). Chats are saved locally. |
| **Live** | Pick sensors from everything the car supports and see a rolling chart for each. Tap a chart for details (min, average, max, time span); long-press and drag to reorder. |
| **Gauges** | Dial or number gauges for the chosen sensors. Long-press to resize, long-press and drag to move. Saved trips with map playback, CSV export, and "Analyse with AI". |
| **Diag** | Stored, pending and permanent fault codes with descriptions, freeze frame, readiness monitors, Mode 06 test results, clearing codes, and scan history. |
| **Settings** | Connection (Bluetooth, Wi-Fi or demo car), My car, trip recording (GPS, background), theme (auto, light, dark), units, and help. |

More:
- **REC button** next to the connection status: appears when connected and records a trip (with GPS if enabled). Tap the red timer to stop.
- **My car**: a profile is made from the VIN (make, model year). The odometer is read on every connect where the car supports it (PID A6). Trips are linked to the car, and a maintenance list (oil, filters, brake fluid, …) shows what is due by distance or date.
- **New car found**: connecting to a car with an unknown VIN offers to add it.
- **Photos to the AI**: photos are shrunk to 1024 px and re-encoded, which drops the location data the camera adds.
- **MCP server**: lets Claude, Gemini or ChatGPT read the car and control the app.

## Build & run
1. Open the folder in **Android Studio** and let Gradle sync. Requires Android 8.0 (API 26) or newer.
2. Run it on a phone or emulator. Choose **Demo car** under Settings → Connection to try it without a car: it simulates a CAN car with live data, two stored codes, a freeze frame, an incomplete EVAP monitor and a failing catalyst Mode 06 test.
3. Unit tests: `./gradlew test`.

## Real car
1. Plug the ELM327 into the OBD-II port and turn the ignition on.
2. **Bluetooth:** pair the adapter in Android Bluetooth settings (PIN 1234 or 0000), then Settings → Connection → Bluetooth → Change and pick it.
   **Wi-Fi:** join the adapter's Wi-Fi network, then Settings → Connection → Wi-Fi (usually 192.168.0.10 : 35000).
3. Tap the status pill → Connect. The first connect can take up to ~15 s while the adapter searches for the protocol.

Adapter tip: cheap "v2.1" clones often drop commands or don't support every protocol. A PIC18F25K80-based v1.5 clone, or a Vgate / OBDLink, saves a lot of debugging.

## AI
**On the phone.** In the AI tab, open the model selector and import a `.litertlm` model, for example Gemma from the LiteRT Community on Hugging Face. Gemma 4 E2B/E4B files that include the image encoder can also look at photos. Expect to need a recent phone with 6–8 GB RAM. Models are not included in this repository.

**Cloud.** Add an OpenRouter API key in the model selector → Cloud and pick a model. Models marked 📷 accept photos. The key is stored encrypted on the phone (Android Keystore). With the cloud backend, the chat, any attached car data and photos are sent to OpenRouter and the chosen model provider.

## MCP server
In the AI tab, open the model selector → AI settings → MCP server and turn it on. The phone then serves **MCP over Streamable HTTP** at `http://<phone-ip>:8765/mcp`. Requests need the token shown in the app (`Authorization: Bearer <token>` header, or `?key=<token>` in the URL).

Tools: `get_status`, `connect_vehicle`, `disconnect_vehicle`, `read_diagnostics`, `read_live_data`, `get_recent_history`, `list_supported_pids`, `set_dashboard_pids`, `navigate_app`, `start_trip_recording`, `stop_trip_recording`, `list_trips`, `get_trip_data`, `get_fault_history`, `clear_fault_codes`.
They go through the same `AppController` as the UI, so whatever the AI does shows up on the phone. `clear_fault_codes` asks for ALLOW/DENY on the phone and counts as "deny" after 60 s.

Connecting a client:
- **Claude Code** (computer on the same Wi-Fi):
  `claude mcp add --transport http obdscan http://<phone-ip>:8765/mcp --header "Authorization: Bearer <token>"`
- **Gemini CLI**: in `~/.gemini/settings.json`, add `"mcpServers": {"obdscan": {"httpUrl": "...", "headers": {"Authorization": "Bearer <token>"}}}`
- **Cloud connectors** (Claude.ai, Claude Desktop, ChatGPT developer mode) need a public HTTPS URL: expose port 8765 with Tailscale Funnel, Cloudflare Tunnel or ngrok, then add `https://<tunnel>/mcp?key=<token>`.
- The **MCP Inspector** (`npx @modelcontextprotocol/inspector`) is the quickest way to try the tools.

Security: anyone with the token can read the car data while the server runs. Use NEW TOKEN to lock old clients out.

## Architecture
```
elm/   Transport.kt        ObdTransport + Bluetooth SPP and Wi-Fi transports
       DemoTransport.kt    simulated ELM327 + CAN car
       RawLog.kt, ReplayTransport.kt  record and replay adapter traffic (debug)
       Elm327.kt           AT init, one command at a time (Mutex), read until '>'
obd/   ObdParser.kt        ISO-TP multi-frame, DTCs, readiness, Mode 06, VIN
       Pids.kt             Mode 01 PID table + formulas
       ObdSession.kt       high-level API + connection state
       LivePoller.kt       round-robin polling, rolling chart window
       DtcDictionary.kt    assets/dtc_generic.csv lookup
data/  Db.kt               Room: fault log, trips, samples, locations
       TripRecorder.kt, TripService.kt, GnssTracker.kt  trip recording (foreground service, GPS)
       TripExport.kt, TripPlayback.kt                   CSV export, map playback
       CarProfile.kt, VinDecoder.kt, Maintenance.kt     cars, VIN decoding, service schedule
       GaugeLayout.kt, Prefs.kt, SecretStore.kt, Units.kt
AppController.kt           shared logic for UI + MCP (connect, scans, cars, confirmations)
mcp/   McpServer.kt        JSON-RPC 2.0 over HTTP (NanoHTTPD)
       McpTools.kt         the 15 tools + JSON schemas
       McpHost.kt, McpService.kt  token, LAN URLs, activity log, foreground service
ai/    LocalLlm.kt         LiteRT-LM engine, model import, CPU/GPU, image input
       CloudLlm.kt         OpenRouter streaming client
       ChatStore.kt, ChatImages.kt  chat history and attached photos
       DiagnosticReport.kt, TripSummary.kt  scan / trip → compact text for LLMs
ui/    MainViewModel.kt, AiViewModel.kt, screens/, components/, theme/
```
The ELM is configured with `ATE0 ATL0 ATS0 ATH0 ATAT1 ATSP0`. Response parsing assumes headers are off. On CAN, live requests add the `1` response-count suffix (`010C1`), which roughly doubles the polling rate.

## Ideas for next steps
- **BLE transport** (Vgate iCar Pro BLE, OBDLink CX)
- **Headers on (`ATH1`)** to tell ECUs apart, plus manufacturer PIDs (Mode 21/22)
- A bigger DTC list in `assets/dtc_generic.csv` (same `CODE,Description` format)
- Fuel economy from MAF and speed
