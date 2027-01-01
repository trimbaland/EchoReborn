# Recipes

## Three ways to get one on the display

**Ask Pepe.** "Hey Pepe, show me a recipe for tortilla" or "enséñame una receta
de lentejas para cuatro". It writes the recipe and puts it on the screen. Like
anything an assistant writes, amounts and times are worth a glance before
cooking.

**From a phone.** Kitchen → All (or Recipe) → **From phone**, then scan the code.
Paste the recipe however it comes: a web page's text, a message, notes, or an
answer from another assistant, in English or Spanish. A link on its own does not
work; copy the recipe's text.

**From an app on the display itself**, using Android's Share.

The last 24 recipes stay on the display. "Open the tortilla recipe again" finds
one by name.

## Cooking

- Ingredients come first. Tap what is missing at home and it goes on the shopping
  list; tap again to take it off.
- Each step is shown as large as it fits. A time written in a step ("simmer for
  20 minutes") becomes a button that starts a timer. For a range, the shorter
  time is used.
- Running timers stay in view above the step.
- "Next step", "repeat that", "siguiente paso" and "ingredientes" work by voice.
- **Read** uses Android's own voice, if the Echo's software has one.

## How pasted text is understood

`RecipeText` looks for the headings most recipes have (Ingredients, Method,
Ingredientes, Elaboración and others) and otherwise goes by what the lines look
like. It keeps words and amounts exactly as written, drops notes, tips and
nutrition, and refuses text in which it cannot find both ingredients and steps.
The strict `ECHO RECIPE 1` format from earlier versions still works, and is how
recipes are stored.

## The phone page

It is open only while its code is on the screen, for ten minutes at most, and
only to the home network. What the phone sends is encrypted with the code
(HMAC-SHA256 in counter mode, then authenticated). The code sits in the part of
the scanned address that phones do not send, so listening to the Wi-Fi reveals
nothing. It cannot protect against someone able to alter traffic on that Wi-Fi,
because a device at home cannot have an https certificate.

**From a linked Android phone** no code is needed: link it once in Settings →
Share from your phone, then use Share → Kitchen display. Not yet tried on real phones.
