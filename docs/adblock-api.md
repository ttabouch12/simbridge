# SimBridge ad blocking: admin API

The SIM phone serves the dashboard and this API on port 8080 (`http://<SIM phone IP>:8080/admin/`,
also `http://pi.hole:8080/admin/` from devices on its hotspot). The API follows Pi-hole v6 where
Pi-hole has the same feature, so Pi-hole clients work against it.

All responses are JSON. Errors: HTTP 4xx/5xx with `{"error":{"key":"...","message":"..."}}`.

## Authentication

`POST /api/auth` body `{"password":"..."}` →
`{"session":{"valid":true,"sid":"<token>","validity":1800,"message":null}}`
(wrong password: HTTP 401 and `"valid":false,"message":"password incorrect"`).

Every other `/api/*` call needs the session id in header `X-FTL-SID: <sid>`, or query parameter
`?sid=<sid>`, or cookie `sid=<sid>`. Missing or expired: HTTP 401.
`DELETE /api/auth` ends the session. Sessions last 30 minutes after the last request.

## Status and statistics

`GET /api/dns/blocking` → `{"blocking":"enabled"|"disabled","timer":null|<seconds left>}`
`POST /api/dns/blocking` body `{"blocking":true|false,"timer":null|<seconds>}` → same shape.

`GET /api/stats/summary` →
```json
{"queries":{"total":1234,"blocked":210,"percent_blocked":17.0,"unique_domains":300,
            "forwarded":800,"cached":224,"types":{"A":700,"AAAA":400,"HTTPS":100,"PTR":4,"OTHER":30}},
 "clients":{"active":3,"total":5},
 "gravity":{"domains_being_blocked":153000,"last_update":1733500000}}
```
Numbers cover the last 24 hours.

`GET /api/history` → `{"history":[{"timestamp":1733500000,"total":40,"cached":5,"blocked":7,"forwarded":28}, ...]}`
144 buckets of 10 minutes, oldest first, covering 24 hours.

`GET /api/stats/top_domains?blocked=false|true&count=10` → `{"domains":[{"domain":"example.com","count":42}],"total_queries":1234,"blocked_queries":210}`

`GET /api/stats/top_clients?count=10` → `{"clients":[{"ip":"10.26.24.91","name":"Pixel-9","count":200}]}`

`GET /api/stats/upstreams` → `{"upstreams":[{"ip":"1.1.1.1","name":"Cloudflare","port":53,"count":700,"statistics":{"response":0.021}}],"forwarded_queries":800,"total_queries":1234}`
(`response` = average reply time in seconds.)

`GET /api/stats/query_types` → `{"types":{"A":700,"AAAA":400,"HTTPS":100,"PTR":4,"OTHER":30}}`

## Query log

`GET /api/queries?length=100&start=0&from=<unix>&until=<unix>&domain=<substring>&client=<ip>&status=<STATUS>&type=<A|AAAA|...>`
→ newest first:
```json
{"queries":[{"id":991,"time":1733500123.45,"type":"A","domain":"ads.example.com",
             "client":{"ip":"10.26.24.91","name":"Pixel-9"},
             "status":"GRAVITY","reply":{"type":"IP","time":0.4},"upstream":null}],
 "recordsTotal":5000,"recordsFiltered":120}
```
`status` is one of: `GRAVITY` (on a block list), `GRAVITY_CNAME` (blocked because a CNAME target is
blocked), `DENYLIST`, `REGEX` (deny regex), `FORWARDED`, `CACHE`, `ALLOWLIST` (forced through by an
allow rule; forwarded), `LOCAL` (local DNS record), `SPECIAL` (answered locally: non-FQDN, private
reverse lookup), `FAILED` (no upstream answer).
`reply.type`: `IP`, `CNAME`, `NODATA`, `NXDOMAIN`, `BLOB`, `SERVFAIL`, `NONE`. `reply.time` in ms.

`POST /api/logs/flush` → `{"flushed":true}` (clears the query log and statistics).

## Block lists (adlists)

`GET /api/lists` →
```json
{"lists":[{"id":1,"address":"https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts",
           "comment":"Default","enabled":true,"type":"block","number":153000,"invalid":12,
           "status":"ok"|"failed"|"never"|"updating","date_updated":1733400000,"error":null}]}
```
`POST /api/lists` body `{"address":"https://...","comment":"","enabled":true}` → `{"lists":[<new list>]}`
`PUT /api/lists/<id>` body `{"comment":"...","enabled":false}` → `{"lists":[<list>]}`
`DELETE /api/lists/<id>` → `{"deleted":true}`

`POST /api/action/gravity` → starts downloading all enabled lists and rebuilding; returns
`{"running":true}`. `GET /api/action/gravity` → `{"running":false,"log":["Downloading ...","..."],"finished":1733500000}`.
Lists are also refreshed automatically every 7 days.

Suggested lists for the UI (`GET /api/lists/suggested` → `{"lists":[{"address":"...","comment":"...","size":"~150k"}]}`).

## Domain rules

`GET /api/domains` →
```json
{"domains":[{"id":7,"domain":"example.com","type":"allow"|"deny","kind":"exact"|"regex",
             "comment":"","enabled":true,"date_added":1733400000}]}
```
`POST /api/domains/<type>/<kind>` body `{"domain":"example.com","comment":"","enabled":true}`
(`type` allow|deny, `kind` exact|regex; for a wildcard send kind `regex` with
`(\.|^)example\.com$`) → `{"domains":[<new>]}`. Invalid regex → HTTP 400.
`PUT /api/domains/<type>/<kind>/<domain urlencoded>` body `{"enabled":false,"comment":"..."}`
`DELETE /api/domains/<type>/<kind>/<domain urlencoded>` → `{"deleted":true}`

`GET /api/search/<domain>` →
`{"search":{"domain":"ads.example.com","gravity":[{"list_id":1,"address":"https://..."}],
  "domains":[{"type":"deny","kind":"regex","domain":"^ads\\."}],"blocked":true,"reason":"GRAVITY"}}`

## Clients (devices on the hotspot)

`GET /api/clients` →
```json
{"clients":[{"mac":"aa:bb:cc:dd:ee:ff","ip":"10.26.24.91","hostname":"Pixel-9","name":"My phone",
             "online":true,"first_seen":1733400000,"last_seen":1733500000,"queries":200}]}
```
`PUT /api/clients/<mac>` body `{"name":"My phone"}` → `{"clients":[<client>]}`
Note: queries that devices send to the hotspot's own DNS arrive through Android's DNS relay, so the
query log shows them as client `hotspot`. Devices that use their own DNS server (for example 8.8.8.8)
are filtered too and appear with their own address.

## Local DNS

`GET /api/config/dns/hosts` → `{"hosts":[{"ip":"10.26.24.1","domain":"nas.lan"}]}`
`POST /api/config/dns/hosts` body `{"ip":"...","domain":"..."}`; `DELETE /api/config/dns/hosts` body same.
`GET /api/config/dns/cnameRecords` → `{"cnameRecords":[{"domain":"a.lan","target":"b.lan"}]}`
`POST` / `DELETE` same pattern with `{"domain":"...","target":"..."}`.
`pi.hole` always resolves to the SIM phone.

## Settings

`GET /api/config` →
```json
{"config":{"dns":{"upstreams":["1.1.1.1","1.0.0.1"],"blockingMode":"NULL"|"NXDOMAIN"|"NODATA"|"IP_NODATA_AAAA",
           "blockedTtl":2,"bogusPriv":true,"domainNeeded":true,"cnameDeepInspect":true,
           "cacheSize":10000,"queryLogging":true,"privacyLevel":0,"retentionDays":7},
           "webserver":{"port":8080}}}
```
`PATCH /api/config` body: any subset of the above, e.g. `{"config":{"dns":{"blockingMode":"NXDOMAIN"}}}`.
Change the password with `{"config":{"webserver":{"password":"new"}}}`.
Upstream presets for the UI: `GET /api/config/upstreams/presets` →
`{"presets":[{"name":"Cloudflare","servers":["1.1.1.1","1.0.0.1"]},{"name":"Google","servers":["8.8.8.8","8.8.4.4"]},{"name":"Quad9","servers":["9.9.9.9","149.112.112.112"]},{"name":"OpenDNS","servers":["208.67.222.222","208.67.220.220"]},{"name":"AdGuard","servers":["94.140.14.14","94.140.15.15"]},{"name":"Mobile operator","servers":["operator"]}]}`
(`operator` means the DNS servers of the SIM phone's own connection.)

`privacyLevel`: 0 show everything, 1 hide domains, 2 hide domains and clients, 3 anonymous (no log).

## System

`GET /api/info/system` →
```json
{"system":{"state":"active"|"waiting_hotspot"|"off"|"error","message":"",
           "hotspot":true,"upstream_iface":"rmnet0","uptime":3600,"memory_mb":42,
           "battery":{"level":71,"charging":false},"version":"2.11.0-beta2",
           "tunnel":{"rx_bytes":123,"tx_bytes":456,"rx_packets":1,"tx_packets":2}}}
```

## Backup

`GET /api/teleporter` → JSON file with lists, domains, local DNS, client names and settings (no
password). `POST /api/teleporter` with that JSON restores it.
