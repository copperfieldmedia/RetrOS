"""Original RetrOS Game Boy diagnostic. CC0-1.0; no commercial game code/assets.

Produces a 32 KiB MBC1 cartridge (or --rtc MBC3) with battery RAM, generated stripes,
a square-wave tone and A-button SRAM increments. The standard cartridge
header is an interoperability structure. The executable program is authored here.
"""
from pathlib import Path
import hashlib
import argparse

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--rtc', action='store_true', help='Exercise a real core RTC region using an MBC3 cartridge.')
parser.add_argument('--output', type=Path, help='Explicit test-output destination.')
args = parser.parse_args()

rom = bytearray(32768)
rom[0x100:0x104] = bytes([0x00, 0xC3, 0x50, 0x01])
rom[0x104:0x134] = bytes.fromhex(
    'CE ED 66 66 CC 0D 00 0B 03 73 00 83 00 0C 00 0D '
    '00 08 11 1F 88 89 00 0E DC CC 6E E6 DD DD D9 99 '
    'BB BB 67 63 6E 0E EC CC DD DC 99 9F BB B9 33 3E')
rom[0x134:0x143] = b'RETROS TEST'.ljust(15, b'\0')
rom[0x147:0x14A] = bytes([0x10 if args.rtc else 3, 0, 2])  # MBC3+RTC or MBC1; RAM+battery; 32 KiB ROM; 8 KiB RAM
rom[0x14A] = 1
code = bytearray()
labels = {}
fixups = []
def emit(*values): code.extend(values)
def label(name): labels[name] = 0x150 + len(code)
def jr(op, name): emit(op, 0); fixups.append((len(code)-1, name))
def write_io(register, value): emit(0x3E, value, 0xE0, register)

emit(0xF3, 0x31, 0xFE, 0xFF)             # DI; LD SP,$fffe
label('vblank')
emit(0xF0, 0x44, 0xFE, 144)             # LDH A,[LY]; CP 144
jr(0x38, 'vblank')                       # JR C until safe to disable LCD
write_io(0x40, 0)
emit(0x3E, 0x0A, 0xEA, 0, 0)           # Enable MBC1/MBC3 SRAM
emit(0xFA, 0, 0xA0, 0xFE, 0xFF)
jr(0x20, 'ram_ready')
emit(0xAF, 0xEA, 0, 0xA0)               # First power-on SRAM seed
label('ram_ready')
emit(0x21, 0, 0x80, 0x06, 8)           # Tile 0: generated checkerboard
label('tile')
emit(0x3E, 0xAA, 0x22, 0x3E, 0x55, 0x22, 0x05)
jr(0x20, 'tile')
emit(0x21, 0, 0x98, 0x01, 0, 4)        # Clear 32x32 tile map to tile 0
label('map')
emit(0xAF, 0x22, 0x0B, 0x78, 0xB1)
jr(0x20, 'map')
write_io(0x47, 0xE4)
write_io(0x26, 0x80)                    # APU power
write_io(0x24, 0x77)                    # Left/right volume
write_io(0x25, 0x11)                    # Channel 1 both speakers
write_io(0x11, 0x80)                    # 50% square wave
write_io(0x12, 0xA0)                    # Constant envelope, safe lower volume
write_io(0x13, 0xD6)
write_io(0x14, 0x86)                    # ~440Hz, trigger
write_io(0x40, 0x91)                    # Enable LCD and background
label('wait_frame')
emit(0xF0, 0x44, 0xFE, 144)
jr(0x38, 'wait_frame')
write_io(0x00, 0x10)                    # Select button rows
emit(0xF0, 0, 0xF0, 0, 0xE6, 1)
jr(0x20, 'no_a')
emit(0xFA, 0, 0xA0, 0x3C, 0xEA, 0, 0xA0) # A increments persistent counter
emit(0xE0, 0x43)                        # Counter changes scrolling
label('no_a')
write_io(0x00, 0x30)
label('wait_active')
emit(0xF0, 0x44, 0xFE, 144)
jr(0x30, 'wait_active')
jr(0x18, 'wait_frame')
for offset, target in fixups:
    displacement = labels[target] - (0x150 + offset + 1)
    assert -128 <= displacement <= 127
    code[offset] = displacement & 255
rom[0x150:0x150+len(code)] = code
checksum = 0
for value in rom[0x134:0x14D]: checksum = (checksum - value - 1) & 255
rom[0x14D] = checksum
checksum = sum(rom) & 65535
rom[0x14E:0x150] = checksum.to_bytes(2, 'big')
destination = args.output or Path(__file__).resolve().parents[2] / ('artifacts/native-tests/retros-diagnostic-rtc.gb' if args.rtc else 'app/src/debug/assets/native/retros-diagnostic.gb')
destination.parent.mkdir(parents=True, exist_ok=True)
destination.write_bytes(rom)
print('Original diagnostic:', len(rom), 'bytes; SHA256', hashlib.sha256(rom).hexdigest())
