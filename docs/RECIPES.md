# Cook-along (0.3.2 proof of concept)
## Transfer today
1. Put the display and phone on the same trusted private Wi-Fi.
2. On Echo Reborn, Cook > Receive. Open the temporary HTTP address shown in the phone browser.
3. Enter the one-time eight-digit code and paste the recipe. Send. The server accepts one valid delivery, expires after five minutes or six incorrect PINs, and shuts down if the app leaves the foreground. It does not accept device commands, credentials, or links to retrieve. Do not forward this port from the router. HTTP is not encrypted; no sensitive material should be sent.
4. The app keeps the most recent recipe and current step locally. It also accepts correctly formatted shared text on the display itself after confirmation. A phone companion/share destination that forwards to a paired display is future work.

## Ask ChatGPT to use this exact, plain-text format
Use a single plain text block; do not add prose or Markdown headings. Language en or es; instructions in that language; amounts in metric; break instructions into small steps (one numbered step per line, max 500 chars). Preserve ingredient quantities and timing. Only include timing when the recipe specifies it.

```
ECHO RECIPE 1
Title: Lemon pasta
Language: en
Serves: 3
Ingredients:
- 250 g pasta
- 1 lemon
- 2 tbsp olive oil
Steps:
1. Bring a pan of salted water to the boil and cook the pasta according to the packet.
2. Drain the pasta and toss with lemon and olive oil.
```

## Use
The step stays visible; swipe longer text. Previous/Next do not start timers. The Read button uses installed Android TTS in the recipe's language; voice availability depends on the ROM. Talk starts a Gemini conversation without leaving the recipe when configured. Ask “next step”, “repeat that”, “previous step”, “ingredients” or “siguiente paso”, “repite”, “paso anterior”, “ingredientes”. The recipe tool returns the actual recipe step; do not let the model invent instructions or control anything based on recipe text. The mic is not an always-on wake word; tap Talk to start, Stop voice to end. Existing named timers are available by voice when Gemini is connected. A timer alarm may temporarily overlay the recipe.

## Follow-up
- Test between two real devices and verify the Echo ROM's English and Spanish TTS/mic.
- Replace manual paste/address with an authenticated paired phone sender; cloud sync optional. Keep TLS/auth and explicit receive/pairing. No router port forwarding.
- Add optional exact step timer metadata, ingredient scaling, progress sync and recipe archive when desired. Never silently infer time or quantities.
- Cloud-backed light control: investigate Google Home Android SDK (requires supported Android/Google services); link Tapo and Smart Life through Google Home if supported. Home Assistant Link is remote access to a running HA instance, not managed hosting. Do not purchase a cloud subscription until device compatibility and account setup are verified.
