# The teleport screen

Takes the place of "Reconfiguring..." and "Loading terrain...": black, with the logo, TELEPORTING and three dots.
`pack/build.py` puts it in the pack.

- `logo.png`, `dots.png`, `word.png`: what every version of Minecraft shows. They stand still.
- `logo_moving.png` (without a face), `dots_moving.png`, `text.vsh`, `text.fsh`: only for Minecraft 26.3, where the text shader
  moves them by the game's clock. On "Reconfiguring..." there is no world, so no clock, and they stand still.
- The four corner pixels of these pictures and of `pictures/tab_logo.png` are a mark for the shader: red 78, green 71,
  blue = piece x 4 + corner (clockwise from the top left), alpha 5, which is too faint to be drawn.
  Pieces: 1 the logo, 2 the dots, 3 a picture that stands still and is only drawn smoothly.
