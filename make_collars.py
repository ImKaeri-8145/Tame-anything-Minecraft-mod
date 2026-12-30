# Writes the textures, models, recipes and names for the collars and remote.
import json, os, struct, zlib

ASSETS = "src/main/resources/assets/modid"
RECIPES = "src/main/resources/data/modid/recipe"
COLORS = {
    "white": (233, 236, 236), "orange": (240, 118, 19), "magenta": (189, 68, 179),
    "light_blue": (58, 175, 217), "yellow": (248, 197, 39), "lime": (112, 185, 25),
    "pink": (237, 141, 172), "gray": (62, 68, 71), "light_gray": (142, 142, 134),
    "cyan": (21, 137, 145), "purple": (121, 42, 172), "blue": (53, 57, 157),
    "brown": (114, 71, 40), "green": (84, 109, 27), "red": (161, 39, 34), "black": (20, 21, 25),
}
METALS = {"iron": (215, 215, 215), "gold": (250, 214, 60)}


def save(path, data):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "wb") as f:
        f.write(data)


def save_json(path, data):
    save(path, json.dumps(data, indent=2).encode())


def png(pixel):
    rows = b"".join(
        b"\0" + b"".join(bytes(pixel(x, y)) for x in range(16)) for y in range(16))

    def chunk(kind, body):
        return struct.pack(">I", len(body)) + kind + body + struct.pack(">I", zlib.crc32(kind + body))

    header = struct.pack(">IIBBBBB", 16, 16, 8, 6, 0, 0, 0)
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", header)
            + chunk(b"IDAT", zlib.compress(rows)) + chunk(b"IEND", b""))


def collar(band, tag):
    def pixel(x, y):
        if 6 <= x <= 9 and 11 <= y <= 14:
            return (*tag, 255)
        ring = ((x - 7.5) / 7) ** 2 + ((y - 7) / 5) ** 2
        if 0.55 <= ring <= 1.1:
            return (*band, 255)
        return (0, 0, 0, 0)
    return pixel


def remote(x, y):
    if 5 <= x <= 10 and 4 <= y <= 14:
        if 7 <= x <= 8 and 6 <= y <= 7:
            return (220, 40, 40, 255)
        return (60, 60, 68, 255)
    if x == 9 and 1 <= y <= 3:
        return (150, 150, 160, 255)
    return (0, 0, 0, 0)


def item(name, model):
    save_json(f"{ASSETS}/items/{name}.json",
              {"model": {"type": "minecraft:model", "model": f"modid:item/{model}"}})


def model(name):
    save_json(f"{ASSETS}/models/item/{name}.json",
              {"parent": "minecraft:item/generated", "textures": {"layer0": f"modid:item/{name}"}})


def recipe(name, ingredients, extra=None):
    result = {"id": f"modid:{name}", "count": 1}
    if extra:
        result["components"] = extra
    save_json(f"{RECIPES}/{name}.json",
              {"type": "minecraft:crafting_shapeless", "ingredients": ingredients, "result": result})


names = {"item.modid.bat_staff": "Bat Staff", "item.modid.remote": "Collar Remote"}
for color, rgb in COLORS.items():
    for metal, shine in METALS.items():
        plain = f"collar_{color}_{metal}"
        electric = f"electric_{plain}"
        label = f"{color.replace('_', ' ').title()} Collar ({metal.title()})"
        save(f"{ASSETS}/textures/item/{plain}.png", png(collar(rgb, shine)))
        model(plain)
        item(plain, plain)
        item(electric, plain)
        recipe(plain, [f"minecraft:{color}_wool", f"minecraft:{metal}_nugget"])
        recipe(electric, [f"modid:{plain}", "minecraft:iron_nugget", "minecraft:redstone"],
               {"minecraft:custom_data": {"fresh": True}})
        names[f"item.modid.{plain}"] = label
        names[f"item.modid.{electric}"] = "Electric " + label

save(f"{ASSETS}/textures/item/remote.png", png(remote))
model("remote")
item("remote", "remote")
save_json(f"{ASSETS}/items/creature_bucket.json",
          {"model": {"type": "minecraft:model", "model": "minecraft:item/water_bucket"}})
names["item.modid.creature_bucket"] = "Creature Bucket"


def outfit(x, y):
    if 5 <= x <= 10 and 7 <= y <= 12:
        return (242, 242, 242, 255)
    if 4 <= x <= 11 and 2 <= y <= 6:
        return (29, 29, 34, 255)
    if 7 <= y <= 14 and 4 - (y - 7) // 3 <= x <= 11 + (y - 7) // 3:
        return (29, 29, 34, 255)
    return (0, 0, 0, 0)


save(f"{ASSETS}/textures/item/maid_outfit.png", png(outfit))
model("maid_outfit")
item("maid_outfit", "maid_outfit")
recipe("maid_outfit", ["minecraft:black_wool", "minecraft:white_wool"])
names["item.modid.maid_outfit"] = "Maid Outfit"
save_json(f"{ASSETS}/lang/en_us.json", names)
