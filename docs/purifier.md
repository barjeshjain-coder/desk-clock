# Mi air purifier: how the Room readings work

The app reads **temperature, humidity and PM2.5** straight from a Xiaomi / Mi air purifier over the home Wi‑Fi. Nothing goes through Xiaomi's cloud, and the phone just has to be on the same Wi‑Fi as the purifier.

## What you need

| Item | What it is | Where to get it |
|---|---|---|
| **IP address** | The purifier's address on your Wi‑Fi, e.g. `192.168.1.17` | Token extractor output, or the router's device list |
| **Token** | 32 hex characters (0–9, a–f): the purifier's encryption key | Token extractor (below). The Mi Home app does not show it |

Reserve the purifier's IP in the router ("DHCP reservation" / "static IP"), so it doesn't change and break the connection.

**Keep the token private.** Don't commit it, paste it into chats or put it in screenshots. Anyone on your Wi‑Fi who has it can control the purifier.

## Getting the token (Xiaomi Cloud Tokens Extractor)

Tool: [PiotrMachowski/Xiaomi-cloud-tokens-extractor](https://github.com/PiotrMachowski/Xiaomi-cloud-tokens-extractor). It only talks to Xiaomi's own servers.

One-time setup on the Mac:

```sh
mkdir -p ~/xiaomi-token-extractor && cd ~/xiaomi-token-extractor
curl -fsSLO https://raw.githubusercontent.com/PiotrMachowski/Xiaomi-cloud-tokens-extractor/master/token_extractor.py
curl -fsSLO https://raw.githubusercontent.com/PiotrMachowski/Xiaomi-cloud-tokens-extractor/master/requirements.txt
python3 -m venv .venv && .venv/bin/pip install -r requirements.txt
```

Run it **in a normal Terminal window**, because it asks questions:

```sh
cd ~/xiaomi-token-extractor && .venv/bin/python -I token_extractor.py -o devices.json
```

- Choose **`q`** (QR code login). It shows a QR at `http://127.0.0.1:31415`. Scan it **with the Mi Home app** (+ → Scan; the normal camera won't work) and approve. No password is typed.
- Press **Enter** at the server question to check **all** regions. Devices can be on an unexpected region: here the purifiers are on **`i2`**, not `in`.
- It prints each device's NAME, IP, TOKEN and MODEL, and saves them to `devices.json` (private, keep it on the Mac).

To run it non-interactively, e.g. from a script: `printf 'q\n\n\n' | .venv/bin/python -I token_extractor.py -o devices.json`, then open the QR from `http://127.0.0.1:31415`.

## Connecting the app

**Option A: setup QR (no typing).** Make a QR code of this link (fill in the real values):

```
deskclock://setup?purip=192.168.1.17&purtoken=<32-hex-token>
```

Scan it with the phone camera → **Open** → **Desk Clock**. The app saves both values and starts reading within seconds. Example with Python (`pip install "qrcode[pil]"`), reading the token from `devices.json` so it never appears on screen:

```sh
python3 -c "
import json,qrcode
d=[d for s in json.load(open('devices.json')) for h in s['homes'] for d in h['devices'] if d.get('model')=='zhimi.airp.mb5'][0]
qrcode.make('deskclock://setup?purip='+d['localip']+'&purtoken='+d['token']).save('setup-QR.png')"
open setup-QR.png
```

Delete `setup-QR.png` afterwards, because it contains the token.

**Option B: type it.** Go to Settings → **Room purifier (Mi)** → IP + token → **Connect**. The line below says `Connected to <model>` or shows the error.

## Supported models

The app asks the purifier for its model (`miIO.info`) once, caches it, and picks which properties to read:

| Family | Models | Protocol | Temperature | Humidity | PM2.5 |
|---|---|---|---|---|---|
| 3 / 3H / Pro H | `zhimi.airpurifier.ma4`, `.mb3`, `.va1`, `.vb2` | MIoT `get_properties` | siid 3 / piid 8 | 3 / 7 | 3 / 6 |
| 4 / 4 Pro / 4 Lite | `zhimi.airp.mb5`, `.mb5a`, `.va2`, `.vb4`, `.rmb1` | MIoT | 3 / 7 | 3 / 1 | 3 / 4 |
| 3C / 4 Compact | `zhimi.airpurifier.mb4`, `zhimi.airp.mb4a`, `xiaomi.airp.cpa4` | MIoT | (no sensor) | (no sensor) | 3 / 4 |
| Older (2, 2S, 2H, Pro…) | `zhimi.airpurifier.m1/m2/v1–v7/ma1/ma2/mc1/mc2/sa1/sa2` | `get_prop` | `temp_dec` ÷ 10 (or `temperature`) | `humidity` | `aqi` |
| Unknown | anything else | MIoT | tries the 4-family layout, then the 3H layout | | |

Tested for real (2026-12-02): **Smart Air Purifier 4 (`zhimi.airp.mb5`)** and **Air Purifier 3H (`zhimi.airpurifier.mb3`)**. Both returned all three readings.

To add a model, add it to `MODELS` (or a new layout to `MIOT`) in `index.html`. Look up the siid/piid on [home.miot-spec.com](https://home.miot-spec.com).

## Protocol (what `MiIO.java` does)

miIO is Xiaomi's local protocol: JSON commands over **UDP port 54321**, encrypted with the device token.

1. **Hello**: send 32 bytes `21 31 00 20` followed by 28 × `ff`. The reply header gives the **device id** (bytes 8–11) and **stamp** (bytes 12–15).
2. **Command**: JSON `{"id":n,"method":"…","params":…}`, encrypted with **AES‑128‑CBC** (PKCS#7 padding):
   - key = `md5(token)`
   - iv = `md5(key + token)`
3. **Packet** = 32-byte header + encrypted body:
   - `0x2131` magic, total length (2 bytes), `0x00000000`, device id, stamp + 1
   - then 16-byte checksum = `md5(header[0..16] + token + encrypted body)`
4. **Reply**: same header, body decrypted with the same key/iv. Trailing NUL bytes are stripped.

Each read does hello + one command, with a 2.5 s timeout and one retry. A reply that won't decrypt means **wrong token**; no reply at all means **wrong IP / not on the same Wi‑Fi**.

## Troubleshooting

| Footer / Settings message | Meaning | Fix |
|---|---|---|
| `Purifier offline` + `No answer from …` | No UDP reply | Check the IP (router list), that the phone is on the same Wi‑Fi (not mobile data / guest network), and that the purifier is powered |
| `Could not decrypt the reply: the token is probably wrong` | Wrong token | Re-run the extractor. The token changes if the purifier is reset or re-paired in Mi Home |
| `Token must be 32 hex characters` | Typo | Use the setup QR instead of typing |
| A reading shows `--` | Model doesn't report it, or unknown mapping | Check the model in Settings; add it to `MODELS` / `MIOT` |
| Room column missing | Purifier not set, or running in a browser | Set it in the Android app |
