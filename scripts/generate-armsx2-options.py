"""Generate and verify the RetrOS settings catalogue from the pinned ARMSX2 libretro definitions."""
import argparse
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
CORE = ROOT / 'native/cores/armsx2'
MANIFEST = ROOT / 'app/src/main/assets/core-manifest.json'


def options():
    source = (CORE / 'upstream/pcsx2-libretro/Main.cpp').read_text(encoding='utf-8')
    table = source.split('kOptionDefinitions[] = {', 1)[1].split('static struct retro_core_options_v2', 1)[0]
    table = re.sub(r'#if defined\(ENABLE_VULKAN\) && defined\(ENABLE_OPENGL\)(.*?)#elif.*?#endif', r'\1', table, flags=re.S)
    pattern = (r'\{"(armsx2_\w+)",\s*"([^"]+)",\s*"[^"]+",\s*(.*?),\s*nullptr,\s*'
               r'"(\w+)",\s*\{(.*?)\{nullptr, nullptr\}\},\s*"([^"]+)"\}')
    result = []
    filters = {'dithering', 'trilinear_filtering', 'mipmapping', 'fxaa', 'texture_filtering', 'anisotropic_filtering', 'blending_accuracy'}
    files = {'no_interlacing_patches', 'widescreen_patches', 'cheats'}
    for key, title, raw_description, category, values, default in re.findall(pattern, table, re.S):
        choices = re.findall(r'\{"([^"]+)",\s*(?:"([^"]+)"|nullptr)\}', values)
        name = key.removeprefix('armsx2_')
        group = 'Filtering' if name in filters else 'Patches' if name in files else category.title()
        desc = ''.join(re.findall(r'"([^"]*)"', raw_description))
        desc = {
            'renderer': 'Vulkan and OpenGL render on the GPU. Software uses the CPU and is useful for diagnosing graphics errors.',
            'bios': 'Auto uses an imported PS2 BIOS. Import your own BIOS image under Emulation → Storage & BIOS.',
            'cheats': 'Load matching user-imported cheat files for this game.',
            'no_interlacing_patches': 'Use matching progressive-scan patches imported under Storage & BIOS.',
            'widescreen_patches': 'Use matching widescreen patches imported under Storage & BIOS. Set Aspect Ratio to 16:9.',
            'multitap': 'Configure the emulated PS2 port topology. RetrOS currently supplies input for player one.',
            'trilinear_filtering': 'Choose how the renderer blends mipmap levels.',
            'mipmapping': 'Use the mipmap levels provided by the game.',
        }.get(name, desc)
        if name == 'bios':
            choices += [('ps2-bios.bin', 'BIOS slot 1'), ('ps2-bios-alt1.bin', 'BIOS slot 2'), ('ps2-bios-alt2.bin', 'BIOS slot 3')]
        values = [value for value, label in choices]
        assert default in values, key
        option = dict(key=key, label=title.removesuffix(' (restart)'), type='choice', default=default,
                      choices=values, description=desc, group=group,
                      restartRequired='(restart)' in title or name=='fast_boot')
        labels = {value: label for value, label in choices if label}
        if labels:
            option['choiceLabels'] = labels
        result.append(option)
    assert {item['key'] for item in result} == set(re.findall(r'\{"(armsx2_\w+)",', table))
    return {'schemaVersion': 1, 'options': result}


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--check', action='store_true')
    args = parser.parse_args()
    descriptor = json.loads(MANIFEST.read_text('utf-8'))
    core = next(core for core in descriptor['cores'] if core['id'] == 'armsx2')
    generated = options()
    path = CORE / 'catalog-options.json'
    if args.check:
        assert core['coreOptions'] == generated == json.loads(path.read_text('utf-8')), 'ARMSX2 settings catalogue needs regeneration'
    else:
        core['coreOptions'] = generated
        path.write_text(json.dumps(generated, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
        MANIFEST.write_text(json.dumps(descriptor, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    print(f"{len(generated['options'])} ARMSX2 options verified")
