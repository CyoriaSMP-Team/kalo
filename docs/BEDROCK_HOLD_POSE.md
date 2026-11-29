# Bedrock held-item pose

Java poses a held item with `display` data on the model. Bedrock has no equivalent, so Kalo
writes an animation on the bone bound to the hand slot (`animations/<ns>_<key>.animation.json`,
one for first person and one for third person).

## How the pose is solved

`BedrockHeldItemPoseSolver` solves Java's `display` for each view against Bedrock's player rig.
Java draws a vertex at `hand + t + Rx·Ry·Rz · S · (v − 8)`; each view has a rig (a fixed rigid map from
that frame into the attachable's geometry), and applying Java's transform through the rig gives
the bone's rotation as one matrix, which is then decomposed into Bedrock's angle order. Scale is
kept per axis. A view the model does not author is Java's identity transform.

The geometry bone's pivot is the model's bounding-box centre; the solver places that centre where
Java would draw it.

## Provenance and license

The solver is derived from the `HeldItemTransform` class of
[ResourcePackManager](https://github.com/MagmaGuy/ResourcePackManager) (MagmaGuy), which its
Modrinth page lists as **LGPL-3.0-only**. The file therefore carries an LGPL-3.0-only header
and is the one part of Kalo that is not MIT. See `THIRD_PARTY_NOTICES.md` and `LICENSES/`.

Its rig constants are facts about vanilla Minecraft (arm pivots, the Java hand position, the
Bedrock first-person pose). Kalo has not re-measured them on a Bedrock client. We have not audited
upstream's own sources. Nothing was taken from java2bedrock.sh (AGPL-3.0).

## Per-item correction

When an item sits wrong, adjust it in its YAML. Values are added to the derived pose
(position in 1/16 block, rotation in degrees, scale multiplies):

```yaml
bedrock:
  hold:
    first_person:
      position: [0, 2, 0]
      rotation: [0, 0, 15]
      scale: 0.8
    third_person:
      position: [0, -1, 0]
```

Every key is optional. `position` and `rotation` must have exactly three numbers; anything else
is rejected with the key's name.
