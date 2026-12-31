# Use SimBridge away from home

By default SimBridge only works on the same Wi-Fi (or the SIM phone's hotspot): the gateway refuses
anything from the internet or mobile data. To use it from anywhere, put both phones on your own
private network (VPN). Your calls and texts stay encrypted end to end (TLS + SRTP) inside it.

## Tailscale (easiest)

1. Install [Tailscale](https://tailscale.com/download/android) on **both** phones and sign in with
   the same account. Keep it on (on the SIM phone, set it to *Always-on VPN* in Android settings).
2. In Tailscale on the SIM phone, note its address (`100.x.y.z`).
3. On the main phone: SimBridge → Settings → *Connection* → *Away from home* → **SIM phone VPN address**
   → enter `100.x.y.z` → Save.
4. Done. At home SimBridge still finds the SIM phone directly; away, it uses the VPN address.

The gateway accepts Tailscale addresses (`100.64.0.0/10`) because they are private and arrive over
the VPN interface, not mobile data.

## Headscale (Tailscale without the company)

[Headscale](https://headscale.net) is a free, open-source replacement for Tailscale's own server. The
phones still use the normal Tailscale app, but your server decides who joins and Tailscale's company
doesn't see your devices. You need a computer that is always on (a home server, a Raspberry Pi or a small
rented server) and an address with HTTPS that both phones can reach from anywhere.

1. Install Headscale on the server: follow its [setup guide](https://headscale.net/stable/setup/install/official/).
   Set `server_url` in its configuration to your address, for example `https://headscale.example.com`.
2. On **both** phones install the Tailscale app, open its settings > *Accounts* > the three dots >
   **Use an alternate server**, and enter that address.
3. The app shows how to approve the phone. Run that command on the server, or create a key for the phone on
   the server and choose **Use an auth key** in the same menu.
4. Note the SIM phone's address in the Tailscale app (`100.x.y.z`) and enter it in SimBridge, as in steps 3
   and 4 above.

When the phones can't reach each other directly, traffic goes through a relay. Headscale uses Tailscale's
relays unless you turn on its own. A relay sees only encrypted data. Menu names can change: Headscale's
[Android page](https://headscale.net/stable/usage/connect/android/) has the current ones.

## WireGuard

Same idea with your own WireGuard server: give both phones a private address (for example
`10.8.0.2` and `10.8.0.3`), make sure they can reach each other, and enter the SIM phone's VPN
address in SimBridge. Don't forward ports 5063/5064 on your router to the SIM phone.

## NetBird and ZeroTier

Any VPN works if it gives both phones a private address (`10.x`, `172.16-31.x`, `192.168.x` or `100.64-127.x`)
and lets them reach each other. [NetBird](https://netbird.io) and [ZeroTier](https://www.zerotier.com) do:
install the app on both phones, join the same network, and enter the SIM phone's address in SimBridge. We
haven't tested these two ourselves.

VPN services that only hide your internet address, such as Mullvad or Proton VPN, don't connect two phones
to each other. Android runs one VPN at a time.

## Connect only through the VPN

<img src="images/simbridge-vpn-only.png" width="240" alt="The SIM phone's VPN address and the switch below it">

*Settings > Connection > Away from home > Connect only through the VPN* appears once the address is saved. SimBridge then
never talks to the SIM phone directly over Wi-Fi, the hotspot, Wi-Fi Direct or Bluetooth, and doesn't
look for it on the network you are on. This hides from a cafe's or hotel's Wi-Fi that you use SimBridge.
If the VPN is off, you get no calls or texts until it is back.

## Battery

A VPN on the SIM phone costs a little battery. Tailscale and WireGuard are light; keep the
SIM phone on a charger if you can.
