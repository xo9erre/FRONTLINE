#!/usr/bin/env python3
"""Genere les mises en page FancyMenu (v3, Forge 1.20.1) a partir de config.env.

Ecrit dans extra/config/fancymenu/ :
  customizablemenus.txt          active la personnalisation de l'ecran titre
  customization/frontline_title.txt
(Le menu pause n'est plus gere par FancyMenu : c'est un ecran du mod, FlPauseScreen.)
  options.txt                    masque la barre d'edition FancyMenu aux joueurs

Format verifie dans le code source FancyMenu 3.11.3 (branche 1.20.1) :
Layout.serialize(), ElementBuilder, ButtonElementBuilder, ActionInstance,
PropertiesParser. Pour retoucher a la main : en jeu, Ctrl+Alt+C affiche la
barre FancyMenu, puis Customization > Edit current layout.
"""
import os
import time

from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
FM = os.path.join(ROOT, "extra", "config", "fancymenu")
ASSET = "[source:local]/config/fancymenu/assets/"

TITLE = "net.minecraft.client.gui.screens.TitleScreen"
PAUSE = "net.minecraft.client.gui.screens.PauseScreen"


def load_config():
    cfg = {}
    for line in open(os.path.join(ROOT, "config.env"), encoding="utf-8"):
        line = line.strip()
        if line and not line.startswith("#") and "=" in line:
            k, v = line.split("=", 1)
            cfg[k.strip()] = v.strip().strip('"')
    return cfg


def container(ctype, props):
    s = ctype + " {\n"
    for k, v in props.items():
        s += f"  {k} = {v}\n"
    return s + "}\n"


def meta(identifier):
    return container("layout-meta", {
        "identifier": identifier,
        "render_custom_elements_behind_vanilla": "false",
        "last_edited_time": str(int(time.time() * 1000)),
        "is_enabled": "true",
        "widget_identifier_revision": "2",
        "randommode": "false",
        "randomgroup": "1",
        "randomonlyfirsttime": "false",
        "layout_index": "0",
    })


def base_element(etype, ident, anchor, x, y, w, h):
    return {
        "element_type": etype,
        "instance_identifier": ident,
        "anchor_point": anchor,
        "x": str(x),
        "y": str(y),
        "width": str(w),
        "height": str(h),
        "stay_on_screen": "false",
        "appearance_delay": "no_delay",
        "fade_in_v2": "no_fading",
        "fade_out": "no_fading",
    }


def image(ident, src, anchor, x, y, w, h):
    p = base_element("image", ident, anchor, x, y, w, h)
    p["source"] = ASSET + src
    return container("element", p)


def button(ident, label, actions, anchor, x, y, w=170, h=18):
    """actions : liste de (type, valeur). Ancien format d'actions en ligne,
    toujours lu par FancyMenu 3.x (ButtonElementBuilder, branche 'legacy')."""
    p = base_element("custom_button", ident, anchor, x, y, w, h)
    p.update({
        "label": "§f§l" + label,
        "hoverlabel": "§0§l" + label,
        "backgroundnormal": ASSET + "button_normal.png",
        "backgroundhovered": ASSET + "button_hover.png",
        "background_texture_inactive": ASSET + "button_inactive.png",
        "restartbackgroundanimations": "true",
        "nine_slice_custom_background": "false",
        "navigatable": "true",
        "description": "",
    })
    for i, (atype, value) in enumerate(actions):
        p[f"[executable_action_instance:{ident}_a{i}][action_type:{atype}]"] = value
    return container("element", p)


def restyle_vanilla(widget_id, label, anchor, x, y, w=170, h=18):
    """Bouton vanilla garde (son action d'origine), deplace et habille comme nos boutons.
    Evite l'action mimicbutton, que FancyMenu ne sait pas executer sur l'ecran pause."""
    p = base_element("vanilla_button", "vanillabtn:" + widget_id, anchor, x, y, w, h)
    p.update({
        "label": "§f§l" + label,
        "hoverlabel": "§0§l" + label,
        "backgroundnormal": ASSET + "button_normal.png",
        "backgroundhovered": ASSET + "button_hover.png",
        "background_texture_inactive": ASSET + "button_inactive.png",
        "restartbackgroundanimations": "true",
        "nine_slice_custom_background": "false",
        "navigatable": "true",
        "is_hidden": "false",
    })
    return container("vanilla_button", p)


def hide_vanilla(widget_id):
    return container("vanilla_button", {
        "element_type": "vanilla_button",
        "instance_identifier": "vanillabtn:" + widget_id,
        "is_hidden": "true",
    })


def background(src):
    return container("menu_background", {
        "instance_identifier": "frontline_bg",
        "background_type": "image",
        "show_background": "true",
        "image_path": ASSET + src,
        "slide": "false",
        "repeat_texture": "false",
        "parallax": "true",
        "parallax_intensity_x": "0.015",
        "parallax_intensity_y": "0.015",
        "invert_parallax": "false",
    })


def logo_size(target_w):
    with Image.open(os.path.join(FM, "assets", "logo.png")) as im:
        return target_w, round(target_w * im.height / im.width)


def title_layout(cfg):
    parts = ["type = fancymenu_layout\n", meta(TITLE), background("title_background_anim.gif")]
    lw, lh = logo_size(170)
    parts.append(image("frontline_logo", "logo.png", "top-left", 22, 18, lw, lh))
    addr = cfg["SERVER_ADDRESS"]
    y0, step = -38, 22
    entries = [
        ("frontline_btn_play", "REJOINDRE LE SERVEUR", [("joinserver", addr)]),
        ("frontline_btn_servers", "SERVEURS", [("mimicbutton", "title_screen:mc_titlescreen_multiplayer_button")]),
        ("frontline_btn_solo", "ENTRAINEMENT (SOLO)", [("mimicbutton", "title_screen:mc_titlescreen_singleplayer_button")]),
        ("frontline_btn_options", "OPTIONS", [("mimicbutton", "title_screen:mc_titlescreen_options_button")]),
        ("frontline_btn_quit", "QUITTER", [("quitgame", "")]),
    ]
    for i, (ident, label, actions) in enumerate(entries):
        parts.append(button(ident, label, actions, "mid-left", 22, y0 + i * step))
    for wid in ("mc_titlescreen_singleplayer_button", "mc_titlescreen_multiplayer_button",
                "mc_titlescreen_realms_button", "mc_titlescreen_options_button",
                "mc_titlescreen_quit_button", "mc_titlescreen_language_button",
                "mc_titlescreen_accessibility_button", "mc_titlescreen_playdemo_button",
                "titlescreen_mods_button", "forge_titlescreen_mods_button",
                "minecraft_logo_widget", "minecraft_splash_widget",
                "minecraft_realms_notification_icons_widget"):
        parts.append(hide_vanilla(wid))
    # Le texte de copyright Mojang et la version restent visibles volontairement.
    return "\n".join(parts)


def pause_layout(cfg):
    parts = ["type = fancymenu_layout\n", meta(PAUSE)]
    parts.append(image("frontline_pause_panel", "pause_panel.png", "top-left", 0, 0, 230, "%guiheight%"))
    lw, lh = logo_size(130)
    parts.append(image("frontline_pause_logo", "logo.png", "top-left", 22, 18, lw, lh))
    y0, step = -33, 22
    # Boutons vanilla deplaces (pas de mimicbutton : "Failed to mimic the click action" sur l'ecran pause).
    entries = [
        ("mc_pausescreen_return_to_game_button", "REPRENDRE"),
        ("mc_pausescreen_advancements_button", "PROGRES"),
        ("mc_pausescreen_options_button", "OPTIONS"),
        ("mc_pausescreen_disconnect_button", "QUITTER LA PARTIE"),
    ]
    for i, (wid, label) in enumerate(entries):
        parts.append(restyle_vanilla(wid, label, "mid-left", 22, y0 + i * step))
    for wid in ("mc_pausescreen_stats_button", "mc_pausescreen_feedback_button",
                "mc_pausescreen_report_bugs_button",
                "mc_pausescreen_lan_button",
                "pause_share_to_lan_button", "pause_player_reporting_button"):
        parts.append(hide_vanilla(wid))
    return "\n".join(parts)


def main():
    cfg = load_config()
    os.makedirs(os.path.join(FM, "customization"), exist_ok=True)
    with open(os.path.join(FM, "customizablemenus.txt"), "w", encoding="utf-8", newline="\n") as f:
        f.write("type = customizablemenus\n\n" + container(TITLE, {}))
    with open(os.path.join(FM, "customization", "frontline_title.txt"), "w", encoding="utf-8", newline="\n") as f:
        f.write(title_layout(cfg))
    # Ancienne mise en page du menu pause : remplacee par l'ecran du mod.
    old = os.path.join(FM, "customization", "frontline_pause.txt")
    if os.path.exists(old):
        os.remove(old)
    # Format Konkrete Config (dependance de FancyMenu). Les options absentes
    # sont recreees avec leur valeur par defaut au premier lancement.
    with open(os.path.join(FM, "options.txt"), "w", encoding="utf-8", newline="\n") as f:
        f.write("##[customization]\nB:show_customization_overlay = 'false';\n")
    print("Mises en page FancyMenu generees.")


if __name__ == "__main__":
    main()
