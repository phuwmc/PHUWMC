# The hats and pets of /cosmetics

- `hats.py`: every hat, as boxes with painted faces. `pets.py`: the pets drawn here, and the ones a friend of the owner made in
  Blockbench (`friends/`). `kit.py`: the tools for both.
- The style: flat bright colours, three tones to a material, the shadow another hue, one block of light, no grain.
- What moves in a hat is its texture (frames); what moves in a pet is its parts, moved by the plugin (`PetRig.java`) by their names:
  `leg_`, `arm_`, `head`, `tail`, `wing_`, `flap_`.
- After a change: `python3 pack/cosmetics/make.py` (writes `models/pets.json` for the plugin) and `python3 pack/build.py`.
- A new hat also needs an entry in `cosmetics.yml` (`model:` its name here).
