# Gamepad Asset Pack

The controller drawings on the controller setup screen are bundled at
`android/app/src/main/res/raw/pad_offset.txt` (the Xbox Series X controller, stick on top) and
`android/app/src/main/res/raw/pad_symmetric.txt` (the DualSense, D-pad on top). They are derived from
the Gamepad Asset Pack by Al. Lopez (AL2009man), https://github.com/AL2009man/Gamepad-Asset-Pack.

> Copyright (c) 2024 Al. Lopez

Licensed under the MIT License — see [LICENSE.txt](LICENSE.txt). The copyright and permission notice
must travel with the drawings. Trademarks depicted remain their owners'.

**Upstream revision:** commit `a6d1113b0b3b2438bbbcb08a33f9a25eb2391d7c` (2024-07-12), files:

- `Controller Asset Pack/Xbox Wireless Controller Images/Default Theme/Theme SVG/Xbox Series X Color/Xbox Series X Controller VSCView Black.svg`
- `Controller Asset Pack/DualSense Controller Image/Default/Theme SVG/DualSense VSCView SVG Midnight Black.svg`

## What was changed

The SVGs were flattened, once, into the line format `PadDrawing` reads: one shape per line as
`PART ROLE RULE FILL STROKE WIDTH PATHDATA`, every transform applied, arcs turned into cubics, and
coordinates scaled to a drawing 1000 units wide. Along the way:

- The Xbox guide button's logo and the PlayStation button's logo were removed. The plain guide button
  circle stays.
- Every colour was turned into its grey, and the letters and symbols on the buttons share one grey, so
  no brand colours remain. Gradients became the grey of their average stop.
- Shapes hidden in the source (the face button dots, the unlit LED variants) were left out.
- Each shape was assigned to the control it belongs to (`A`, `DPAD_UP`, `LEFT_TRIGGER` and so on), `BODY`, or
  for the Xbox pad's one-piece D-pad and bumpers `DPAD` and `BUMPERS`, which the app lights a wedge or
  a side of.

To redo the conversion from a new upstream revision, apply the same steps to the two files above and
keep the line format; `PadDrawingTest` checks that every labelled control still has a part.
