import javax.sound.midi.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Listens to Akai MIDI keyboards / pad controllers (MPK, LPK, MPD, LPD, APC, Advance...)
 * and prints every incoming message in readable form.
 *
 * Usage:
 *   java src/MidiListener.java                  auto-detect Akai devices and listen (re-connects on plug/unplug)
 *   java src/MidiListener.java --list           list every MIDI input the system exposes
 *   java src/MidiListener.java --device mpk     listen to inputs whose name contains "mpk"
 *   java src/MidiListener.java --all            listen to every MIDI input
 *   java src/MidiListener.java --raw            also print the raw bytes of each message
 *
 * Class name is kept as MidiListener (the IDE run configuration points at it).
 */
class MidiListener {

    /** Lower-case fragments that identify Akai Professional gear in Windows/macOS/Linux port names. */
    private static final String[] AKAI_HINTS = {"akai", "mpk", "lpk", "mpd", "lpd", "apc", "advance"};

    private static final String[] NOTE_NAMES =
            {"C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"};

    private static final Map<Integer, String> CC_NAMES = Map.ofEntries(
            Map.entry(1, "Mod wheel"), Map.entry(2, "Breath"), Map.entry(4, "Foot"),
            Map.entry(5, "Portamento time"), Map.entry(7, "Volume"), Map.entry(10, "Pan"),
            Map.entry(11, "Expression"), Map.entry(64, "Sustain"), Map.entry(65, "Portamento"),
            Map.entry(66, "Sostenuto"), Map.entry(67, "Soft pedal"), Map.entry(71, "Resonance"),
            Map.entry(74, "Cutoff"), Map.entry(91, "Reverb"), Map.entry(93, "Chorus"),
            Map.entry(120, "All sound off"), Map.entry(121, "Reset controllers"),
            Map.entry(123, "All notes off"));

    private static boolean raw = false;

    // ------------------------------------------------------------------ main

    public static void main(String[] args) throws Exception {
        boolean list = false, all = false;
        String filter = null;

        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--list", "-l" -> list = true;
                case "--all", "-a" -> all = true;
                case "--raw", "-r" -> raw = true;
                case "--device", "-d" -> {
                    if (i + 1 >= args.length) { usage(); return; }
                    filter = args[++i].toLowerCase(Locale.ROOT);
                }
                default -> { usage(); return; }
            }
        }

        if (list) {
            listInputs();
            return;
        }

        Map<String, Port> open = new ConcurrentHashMap<>();
        Set<String> reportedFailures = new HashSet<>();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> open.values().forEach(Port::close)));

        System.out.println("Listening for " + (filter != null ? "\"" + filter + "\"" : all ? "all MIDI inputs" : "Akai devices")
                + " - plug in / unplug is handled automatically. Ctrl+C to quit.");

        boolean hintShown = false;
        while (true) {
            scan(open, reportedFailures, filter, all);
            if (open.isEmpty() && !hintShown) {
                hintShown = true;
                System.out.println("No matching MIDI input found yet. Waiting for one to appear...");
                System.out.println("Inputs the system currently sees:");
                listInputs();
                System.out.println("(use --device <name part> to pick one, or --all)");
            }
            Thread.sleep(2000);
        }
    }

    private static void usage() {
        System.out.println("Usage: java src/MidiListener.java [--list] [--device <name part>] [--all] [--raw]");
    }

    // ------------------------------------------------------- device handling

    /** Opens newly appeared matching inputs and closes ones that disappeared. */
    private static void scan(Map<String, Port> open, Set<String> reportedFailures, String filter, boolean all) {
        Set<String> present = new HashSet<>();
        Map<String, Integer> occurrences = new HashMap<>();

        for (MidiDevice.Info info : MidiSystem.getMidiDeviceInfo()) {
            MidiDevice device;
            try {
                device = MidiSystem.getMidiDevice(info);
            } catch (MidiUnavailableException e) {
                continue;
            }
            if (!isInput(device) || !matches(info, filter, all)) continue;

            // Identical names are possible (two keyboards of one model), so number them.
            String base = info.getName() + "|" + info.getVendor() + "|" + info.getDescription();
            String key = base + "#" + occurrences.merge(base, 1, Integer::sum);
            present.add(key);

            if (open.containsKey(key)) continue;
            try {
                Port port = new Port(info.getName(), device);
                open.put(key, port);
                reportedFailures.remove(key);
                System.out.println("[connected] " + info.getName());
            } catch (MidiUnavailableException e) {
                // On Windows a MIDI port can only be opened by one program at a time.
                if (reportedFailures.add(key)) {
                    System.out.println("[busy] Could not open \"" + info.getName() + "\" (" + e.getMessage() + ").");
                    System.out.println("       Close your DAW / other MIDI apps that use it; will retry automatically.");
                }
            }
        }

        for (Iterator<Map.Entry<String, Port>> it = open.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, Port> entry = it.next();
            if (!present.contains(entry.getKey())) {
                System.out.println("[disconnected] " + entry.getValue().label);
                entry.getValue().close();
                it.remove();
            }
        }
        reportedFailures.retainAll(present);
    }

    private static boolean isInput(MidiDevice device) {
        return !(device instanceof Sequencer) && !(device instanceof Synthesizer)
                && device.getMaxTransmitters() != 0;
    }

    private static boolean matches(MidiDevice.Info info, String filter, boolean all) {
        if (all) return true;
        String text = (info.getName() + " " + info.getDescription() + " " + info.getVendor()).toLowerCase(Locale.ROOT);
        if (filter != null) return text.contains(filter);
        for (String hint : AKAI_HINTS) {
            if (text.contains(hint)) return true;
        }
        return false;
    }

    private static void listInputs() {
        int count = 0;
        for (MidiDevice.Info info : MidiSystem.getMidiDeviceInfo()) {
            try {
                if (isInput(MidiSystem.getMidiDevice(info))) {
                    System.out.println("  - " + info.getName() + "  [" + info.getDescription() + ", " + info.getVendor() + "]");
                    count++;
                }
            } catch (MidiUnavailableException ignored) {
            }
        }
        if (count == 0) System.out.println("  (none)");
    }

    /** One opened MIDI input port; receives messages from its transmitter. */
    private static final class Port implements Receiver {
        final String label;
        private final MidiDevice device;
        private final Transmitter transmitter;

        Port(String label, MidiDevice device) throws MidiUnavailableException {
            this.label = label;
            this.device = device;
            device.open();
            try {
                this.transmitter = device.getTransmitter();
                this.transmitter.setReceiver(this);
            } catch (MidiUnavailableException | RuntimeException e) {
                device.close();
                throw e;
            }
        }

        @Override
        public void send(MidiMessage message, long timeStamp) {
            String text = describe(message);
            if (text == null && !raw) return;
            StringBuilder line = new StringBuilder("[").append(label).append("] ");
            line.append(text != null ? text : "(ignored realtime)");
            if (raw) line.append("   <").append(hex(message.getMessage(), 24)).append(">");
            System.out.println(line);
        }

        @Override
        public void close() {
            try {
                transmitter.close();
            } catch (RuntimeException ignored) {
            }
            try {
                device.close();
            } catch (RuntimeException ignored) {
            }
        }
    }

    // --------------------------------------------------------------- decoding

    /** Human-readable text for a message, or null for noise (clock / active sensing). */
    static String describe(MidiMessage msg) {
        if (msg instanceof SysexMessage sx) {
            byte[] d = sx.getMessage();
            boolean akai = d.length > 1 && (d[1] & 0xFF) == 0x47;
            return "SysEx" + (akai ? " (Akai)" : "") + ", " + d.length + " bytes: " + hex(d, 16);
        }
        if (!(msg instanceof ShortMessage sm)) {
            return "Meta/other message, " + msg.getLength() + " bytes";
        }

        int status = sm.getStatus();
        if (status >= 0xF0) {
            return switch (status) {
                case ShortMessage.TIMING_CLOCK, ShortMessage.ACTIVE_SENSING -> null;
                case ShortMessage.START -> "Transport: START";
                case ShortMessage.CONTINUE -> "Transport: CONTINUE";
                case ShortMessage.STOP -> "Transport: STOP";
                case ShortMessage.SYSTEM_RESET -> "System reset";
                default -> String.format("System message 0x%02X", status);
            };
        }

        int ch = sm.getChannel() + 1;
        int d1 = sm.getData1(), d2 = sm.getData2();
        String where = "ch" + ch + (ch == 10 ? " (pads/drums)" : "");

        return switch (sm.getCommand()) {
            case ShortMessage.NOTE_ON -> d2 == 0
                    ? "Note OFF  " + noteName(d1) + " (" + d1 + ")  " + where
                    : "Note ON   " + noteName(d1) + " (" + d1 + ")  vel " + d2 + "  " + where;
            case ShortMessage.NOTE_OFF ->
                    "Note OFF  " + noteName(d1) + " (" + d1 + ")  vel " + d2 + "  " + where;
            case ShortMessage.POLY_PRESSURE ->
                    "Aftertouch (key) " + noteName(d1) + "  pressure " + d2 + "  " + where;
            case ShortMessage.CHANNEL_PRESSURE ->
                    "Aftertouch (channel)  pressure " + d1 + "  " + where;
            case ShortMessage.PROGRAM_CHANGE ->
                    "Program change -> " + d1 + "  " + where;
            case ShortMessage.PITCH_BEND -> {
                int value = ((d2 << 7) | d1) - 8192;
                yield String.format("Pitch bend %+5d (%+.0f%%)  %s", value, value * 100.0 / (value < 0 ? 8192 : 8191), where);
            }
            case ShortMessage.CONTROL_CHANGE -> describeControl(d1, d2, where);
            default -> String.format("Unknown status 0x%02X  %d %d", status, d1, d2);
        };
    }

    private static String describeControl(int cc, int value, String where) {
        String name = CC_NAMES.getOrDefault(cc, "knob/control");
        if (cc == 64 || cc == 65 || cc == 66 || cc == 67) {
            return "CC " + cc + " " + name + (value >= 64 ? " ON" : " OFF") + "  " + where;
        }
        int filled = Math.round(value / 127f * 20);
        String bar = "#".repeat(filled) + ".".repeat(20 - filled);
        return String.format("CC %3d %-16s %3d [%s]  %s", cc, name, value, bar, where);
    }

    /** MIDI note number to name; 60 = C4 (middle C). */
    static String noteName(int note) {
        return NOTE_NAMES[note % 12] + (note / 12 - 1);
    }

    private static String hex(byte[] data, int max) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < data.length && i < max; i++) {
            sb.append(String.format("%02X ", data[i] & 0xFF));
        }
        if (data.length > max) sb.append("...");
        return sb.toString().trim();
    }
}
