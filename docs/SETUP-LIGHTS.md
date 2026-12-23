# Connect lights and plugs

Open **Devices**. Smart Life and Tapo appear together in one list, and voice
works across both: "turn on the coffee machine", "apaga la luz del salón".
Nothing else has to be left running.

## Tapo

The display talks to Tapo bulbs, plugs and switches directly over your Wi-Fi.

1. On your phone, in the Tapo app: **Me → Third-Party Services → Third-Party
   Compatibility → on**. If it is already on, turn it off and on again.
2. On the Echo: **Devices → Connect Tapo → From my phone**, scan the code and enter
   your Tapo e-mail and password there. Both are case-sensitive.
3. The Echo and the Tapo devices must be on the same Wi-Fi network.

The password is turned into a one-way hash and discarded. The hash is encrypted
on the device. **Manage → Tapo → Look for new devices** finds later additions.

If a device is reported as locked, step 1 has not reached it yet. If the whole
search finds nothing, check that the router does not isolate Wi-Fi devices from
each other (often called AP, client or guest isolation).

Not covered: power strips, hubs, sensors and cameras.

## Smart Life

Smart Life has no direct local login, so it needs a free Tuya developer project.

1. At iot.tuya.com create a Cloud project for **Smart Home** in the data centre
   your account uses, then **Devices → Link App Account** and scan the QR code
   with the Smart Life app.
2. On the Echo: **Devices → Connect Smart Life → From my phone**, scan the code,
   choose the same data centre, and paste the Access ID, Access Secret and UID.

The free Tuya service is a trial that has to be extended from time to time under
**Cloud → Cloud Services → IoT Core**. When it lapses every request fails and
Devices shows "Check the connection and Tuya access"; Tapo keeps working.

Bulbs, strips, sockets, power strips and wall switches are listed. Each outlet
of a multi-socket is shown separately.

## Home Assistant (optional)

**Manage → Home Assistant** still accepts a local address and a long-lived token
for a non-admin user. Its lights join the same list.

## Behaviour worth knowing

- A tile says "Turning on…" until the device itself reports the new state.
- If two devices share a name, the app is added in brackets.
- Asking for a *light* never switches a plug whose name is not a light, so
  "garage light" cannot turn off "Garage fridge".
- One app being offline does not hide the devices from the other.
