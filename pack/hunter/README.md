# The Stalker's model in the pack

BetterModel moves the Stalker of Hunters vs Runners (`models/hunter.bbmodel`), and asks the player's game for items by name.
These are those items, so the model shows with this pack alone and BetterModel's own pack is not needed.

- `parts.json`: BetterModel's name of each part (from what is in it: the same in 3.8.0 and 3.9.0, and with other models beside it)
  and the file in `parts/` that draws it. `hunter.png` is the texture.
- After a change to `models/hunter.bbmodel`: put it in BetterModel, take `items/` and `models/` of its `build.zip`, and make these again.
