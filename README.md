# Akai Controller

Console listener for Akai MIDI keyboards and pad controllers (MPK, LPK, MPD, LPD, APC, Advance). Uses only the built-in `javax.sound.midi`, so there are no dependencies.

## Run

```
java src/MidiListener.java                 # auto-detect Akai devices and listen
java src/MidiListener.java --list          # show every MIDI input the system exposes
java src/MidiListener.java --device mini   # listen to inputs whose name contains "mini"
java src/MidiListener.java --all           # listen to every MIDI input
java src/MidiListener.java --raw           # also print raw bytes
```

## What it understands

- Note on/off (note names with middle C = C4; velocity-0 note-on treated as off)
- Pads (channel 10 is flagged as pads/drums)
- Knobs and CCs, with names for common ones (mod wheel, volume, pan, sustain...) and a level bar
- Pitch bend (14-bit, shown as -8192..8191 and percent)
- Channel and per-key aftertouch, program change, transport, SysEx (Akai manufacturer ID recognised)
- Clock and active-sensing spam is hidden (shown only with `--raw`)
- Plugging in or unplugging the keyboard while running is detected automatically

## Troubleshooting

- **"[busy] Could not open ..."**: on Windows a MIDI port can only be used by one program at a time. Close your DAW or other MIDI apps; the listener retries every 2 seconds.
- **Nothing detected**: run `--list`, then use `--device <part of the name>`.
- Multi-port models (e.g. MPK249) show several inputs; all matching ports are opened and each line is labelled with its port.
