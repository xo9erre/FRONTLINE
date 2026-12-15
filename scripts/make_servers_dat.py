#!/usr/bin/env python3
"""Ecrit un servers.dat (NBT non compresse) contenant le serveur de config.env.

Usage : python3 scripts/make_servers_dat.py <fichier_sortie>
"""
import os
import struct
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def load_config():
    cfg = {}
    for line in open(os.path.join(ROOT, "config.env"), encoding="utf-8"):
        line = line.strip()
        if line and not line.startswith("#") and "=" in line:
            k, v = line.split("=", 1)
            cfg[k.strip()] = v.strip().strip('"')
    return cfg


def s(text):
    b = text.encode("utf-8")
    return struct.pack(">H", len(b)) + b


def tag_string(name, value):
    return b"\x08" + s(name) + s(value)


def tag_byte(name, value):
    return b"\x01" + s(name) + struct.pack(">b", value)


def main():
    cfg = load_config()
    entry = tag_string("name", cfg["SERVER_NAME"]) + tag_string("ip", cfg["SERVER_ADDRESS"]) \
        + tag_byte("acceptTextures", 1) + b"\x00"
    servers = b"\x09" + s("servers") + b"\x0a" + struct.pack(">i", 1) + entry
    data = b"\x0a" + s("") + servers + b"\x00"
    with open(sys.argv[1], "wb") as f:
        f.write(data)


if __name__ == "__main__":
    main()
