
from __future__ import annotations

import os

Import("env")

def _patch(tusb_config_path: str) -> None:
    if not os.path.exists(tusb_config_path):
        return
    with open(tusb_config_path, "r", encoding="utf-8") as fh:
        original = fh.read()
    needle = "#define CFG_TUD_HID \t\t\t\tCONFIG_TINYUSB_HID_ENABLED"
    replacement = "#define CFG_TUD_HID 3 /* android-control: was CONFIG_TINYUSB_HID_ENABLED */"
    if replacement in original:
        patched = original
    elif needle not in original:

        alt = "#define CFG_TUD_HID"
        idx = original.find(alt)
        if idx == -1:
            print(
                f"[android-control] WARNING: could not find CFG_TUD_HID line in "
                f"{tusb_config_path}; multi-HID may not work."
            )
            return
        line_end = original.find("\n", idx)
        if line_end == -1:
            return
        patched = original[:idx] + replacement + original[line_end:]
    else:
        patched = original.replace(needle, replacement, 1)

    cdc_marker = "#define CFG_TUD_CDC 1 /* android-control */"
    if cdc_marker not in patched:
        idx = patched.find("#define CFG_TUD_CDC")
        if idx != -1:
            line_end = patched.find("\n", idx)
            if line_end != -1:
                patched = patched[:idx] + cdc_marker + patched[line_end:]
        else:
            print(
                f"[android-control] WARNING: could not find CFG_TUD_CDC line in "
                f"{tusb_config_path}; CDC may not work."
            )

    with open(tusb_config_path, "w", encoding="utf-8") as fh:
        fh.write(patched)
    print(f"[android-control] patched CFG_TUD_HID → 3, CFG_TUD_CDC → 1 in {tusb_config_path}")

framework_dir = env.PioPlatform().get_package_dir("framework-arduinoespressif32")
for soc in ("esp32s3", "esp32s2"):
    candidate = os.path.join(
        framework_dir,
        "tools", "sdk", soc, "include",
        "arduino_tinyusb", "include", "tusb_config.h",
    )
    _patch(candidate)
