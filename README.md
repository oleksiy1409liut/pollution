DOWNLOLAD FROM THE RELEASES PAGE OR THE RELEASES FOLDER 

(CLICK ON README.md TO VIEW THE NORMAL VERSION OF GUIDE, THE PREVIEW ON MAIN PAGE OF GITHUB IS HI)

# pollution
A simple java mod that adds a pollution system to mindustry, all factory buildings, drills and most power generators produce pollution, this is also a library mod, download from releases.
theres a new feature where some tiles consume pollution, grass and moss/spore moss eat 0.002 of it a tick while sand/darksand, snow/ice and all water tiles eat 0.001, this is to make dormant pollution clouds die out slowly.
theres also a tile growing block type to grow certain blocks/tiles/walls.
# how to use in json modding
for modding in json/hjson, these are the variables:

```pollutionPerTick: how much pollution the block makes per tick (default is 0.01) (if its negative it takes away pollution)```

```producesPollution: determines if it produces pollution, default is false```

```crafter type: PollutionCrafter: allows the consumption of pollution in its recipe```

```pollutionRange: the range from which the block consumes pollution, default is 0 which only consumes from its tiles```

```absorbsPollution: (true/false): whether the tile/wall consumes pollution```

```pollutionAbsorbsPerTick: (default is 0.001): how much pollution a tick it consumes```

```crafter type: TileGrower: consumes anything to grow new tiles/walls/blocks in a range```

```growBlocks: []: what blocks/tiles/floors/walls/ores it grows, any 1x1 block is accepted but not bigger.```

```growRange: 1          range of tiles from the block's center```

```growCooldown: 60     the cooldown between each growth, in ticks (1 second=60 ticks)```

```growAmount: 1         things per growth```

```growRandom: false/true     false: spread outward, true: anywhere in range```

```growUnderBuildings: falte/true    default is true, chooses if things grow under buildings```

pollution damage:

```takesPollutionDamage: true/false: whether it takes damage from pollution, default is 1```

```pollutionDamage: number: how much damage it takes every second```

```pollutionDamageThreshold: default is 10, determines above how much pollution the block takes damage```

example code for PollutionCrafter: 
```
type: PollutionCrafter
size: 2
craftTime: 60
outputItem: {item: silicon, amount: 1}
heatRequirement: 10            # optional, 0 means no heat needed
pollutionRange: 1              # optional, how many extra tiles around the block it draws from
consumes: {
  items: [{item: sand, amount: 2}]
  liquid: {liquid: water, amount: 0.1}
  power: 1
  pollution: 0.02              # 0.02 pollution per tick at full speed
}
```
also you can use:
```
{
  type: "PollutionCrafter",
  category: "crafting",
  name: "Cuprocarbon Oven",
  description: "Smelts graphite, copper and pyratite into cuprocarbon.",
  itemCapacity: 20

  consumes: {
    items: [
      copper/2
      graphite/1
    ]
    power: 1.5
    pollution: 0.02   // pollution used per tick
  }
  craftTime: 90

  outputItems: [
    copper/2
  ]

  size: 3,
  health: 600,

  requirements: [
    "copper/80",
    "lead/60",
    "graphite/40"
  ],
}
```
(this is modified json code of a building from my other mod)
this mod may receive updates with new content.
it has been assisted by claude as im not the best at java coding.
crafter type: TileGrower: it grows tiles/walls/1x1 buildings with some tweakable variables
heres some example code for it:

```# Put in a JSON/HJSON mod at content/blocks/moss-grower.hjson```
```
type: TileGrower
name: "Moss Grower"
description: "Spreads moss and grass around itself."
category: crafting
size: 2
requirements: [copper/80, lead/60]

consumes: {
  items: [spore-pod/1]
  liquids: [water/0.1]
  power: 1
  pollution: 0.02            # eats pollution too
}
craftTime: 60

growBlocks: [moss, grass]    # floors, ores, static walls or 1x1 buildings
growRange: 8                 # tiles from the block's center
growCooldown: 120            # ticks of running between growths
growAmount: 1                # things per growth
growRandom: false            # false = spread outward from itself; true = anywhere in range

# optional outputs besides outputItems / outputLiquids:
# powerProduction: 0.5       # power per tick
# heatOutput: 4              # heat for adjacent heat-using blocks
# pollutionPerTick: -0.05    # negative removes pollution while running
```

new tile conversion and unit damage variables:

```pollutionConvertThreshold: over how much pollution the tile converts```

```pollutionConvertTo: "stone": any ore/floor/wall/1x1 building, converts to that```

heres some example code for the floor:

```
{
  type: Floor
  variants: 3
  itemDrop: sand

  # What the floor becomes. Allowed: another floor, an ore, a static wall or a 1x1 building.
  # Write the name of the block (add your mod prefix for your own blocks, e.g. "mymod-rotten-ground").
  #   floor    ->  pollutionConvertTo: "stone"
  #   ore      ->  pollutionConvertTo: "ore-scrap"       (only the ore overlay is replaced)
  #   wall     ->  pollutionConvertTo: "stone-wall"      (only goes on empty tiles)
  #   building ->  pollutionConvertTo: "copper-wall"     (1x1 only, empty tiles only, derelict team)
  # Use "none" to stop a floor from converting at all (grass, moss and spore moss turn to stone by default).
  pollutionConvertTo: "stone"

  # Pollution per tile above which the floor converts. Default is 10.
  pollutionConvertThreshold: 15
}
```
unit pollution damage:

```pollutionDamageThreshold: over how much pollution it takes damage```

```pollutionDamage: how much damage unit takes every second```

```takesPollutionDamage: true/false, defaults to false```

example code: 
```
# For your own unit, put the same three keys in its normal unit file next to type, health, etc.
{
  # Turn damage from pollution on/off. (Vanilla crawlers have it on: 1 per second above 10.)
  takesPollutionDamage: true

  # Damage per second while the tile the unit stands on is polluted above the threshold below.
  pollutionDamage: 2

  # Pollution on the unit's tile above which it takes damage (default 10).
  pollutionDamageThreshold: 5
}
```
