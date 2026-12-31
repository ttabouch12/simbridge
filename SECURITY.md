# Security policy

## Reporting a vulnerability

Please don't open a public issue for a security problem. Use GitHub's private reporting instead:
**Security → Report a vulnerability** on this repository, or
write to simbridge.dev@gmail.com if you have no GitHub account. Include the SimBridge versions, the phone
models and what someone could do with the problem. I'll reply as soon as I can and credit you in
the changelog unless you'd rather not be named.

Only the latest release and the latest beta get fixes.

## How SimBridge is protected

The design is described under *Security & privacy* in the [README](README.md#security--privacy).
In short:

- Pairing by QR code: a pinned TLS key and a random 20-character password, stored encrypted with
  the Android Keystore on both phones.
- SIP over TLS 1.3, SRTP audio required, a fresh digest answer on every call, text and control
  message, and a ban after repeated wrong passwords.
- Every listener on the SIM phone refuses mobile data and public addresses.
- Updates install only when signed with the release key already on the phone.

## Things to know as a user

- Anyone who can unlock your SIM phone can use your SIM. Keep a screen lock on it.
- Turning on the iPhone (Linphone) link or SMS forwarding to a chat service sends your calls or
  texts through that service's servers.
- *Allow other SIP apps* (plain SIP/UDP) is unencrypted; leave it off unless you need it.
- If a main phone is lost, use *New key* on the SIM phone: every main phone is unpaired at once.
