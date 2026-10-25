import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;

/**
 * Virtual HID touchscreen for Android via /dev/uhid.
 * Run as shell: app_process -Djava.class.path=/data/local/tmp/uhid /data/local/tmp/uhid UhidTouch
 * Commands over TCP 127.0.0.1:7777:
 *   tap X Y
 *   swipe X1 Y1 X2 Y2 DURATION_MS
 *   longpress X Y DURATION_MS
 *   key down|up SCANCODE? (not implemented)
 */
public class UhidTouch {
    static final int UHID_CREATE2 = 11;
    static final int UHID_INPUT2 = 12;
    static final int UHID_DESTROY = 10;

    static final int W = 1080;
    static final int H = 2340;

    static RandomAccessFile uhid;
    static final Object writeLock = new Object();

    // 1 finger, report id 1: flags(1) + X(16) + Y(16)
    static final byte[] DESC = new byte[] {
        0x05, 0x0d,              // Usage Page (Digitizers)
        0x09, 0x04,              // Usage (Touch Screen)
        (byte)0xa1, 0x01,        // Collection (Application)
        (byte)0x85, 0x01,              //   Report ID (1)
        0x09, 0x22,              //   Usage (Finger)
        (byte)0xa1, 0x02,        //   Collection (Logical)
        0x05, 0x0d,              //     Usage Page (Digitizers)
        0x09, 0x33,              //     Usage (Touch)
        0x15, 0x00,              //     Logical Minimum (0)
        0x25, 0x01,              //     Logical Maximum (1)
        0x75, 0x01,              //     Report Size (1)
        (byte)0x95, 0x01,              //     Report Count (1)
        (byte)0x81, 0x02,        //     Input (Data,Var,Abs)
        0x09, 0x32,              //     Usage (In Range)
        (byte)0x81, 0x02,        //     Input (Data,Var,Abs)
        (byte)0x95, 0x06,              //     Report Count (6)
        (byte)0x81, 0x03,        //     Input (Const,Var,Abs)
        0x05, 0x01,              //     Usage Page (Generic Desktop)
        0x09, 0x30,              //     Usage (X)
        0x15, 0x00,              //     Logical Minimum (0)
        0x26, (byte)0xff, 0x7f,  //     Logical Maximum (32767)
        0x75, 0x10,              //     Report Size (16)
        (byte)0x95, 0x01,              //     Report Count (1)
        (byte)0x81, 0x02,        //     Input (Data,Var,Abs)
        0x09, 0x31,              //     Usage (Y)
        0x26, (byte)0xff, 0x7f,  //     Logical Maximum (32767)
        (byte)0x81, 0x02,        //     Input (Data,Var,Abs)
        (byte)0xc0,              //   End Collection
        (byte)0xc0               // End Collection
    };

    static void writeIntLE(OutputStream os, int v) throws IOException {
        os.write(v & 0xff); os.write((v >> 8) & 0xff);
        os.write((v >> 16) & 0xff); os.write((v >> 24) & 0xff);
    }
    static void writeShortLE(OutputStream os, int v) throws IOException {
        os.write(v & 0xff); os.write((v >> 8) & 0xff);
    }
    static void putFixed(byte[] b, int off, int len, String s) {
        byte[] t = s.getBytes(StandardCharsets.UTF_8);
        System.arraycopy(t, 0, b, off, Math.min(t.length, len - 1));
    }

    static void create() throws IOException {
        uhid = new RandomAccessFile("/dev/uhid", "rw");
        byte[] buf = new byte[4 + 128 + 64 + 64 + 2 + 2 + 4 + 4 + 4 + 4 + 4096];
        int p = 0;
        // type
        buf[p++] = (byte)(UHID_CREATE2 & 0xff); buf[p++] = 0; buf[p++] = 0; buf[p++] = 0;
        putFixed(buf, p, 128, "QingYueTool Touch"); p += 128;
        putFixed(buf, p, 64, "uhid/virtual"); p += 64;
        putFixed(buf, p, 64, "reader-tool"); p += 64;
        buf[p++] = (byte)(DESC.length & 0xff); buf[p++] = (byte)(DESC.length >> 8);
        buf[p++] = 0x03; buf[p++] = 0x00; // BUS_USB
        int[] ints = {0x1234, 0x5678, 1, 0};
        for (int v : ints) {
            buf[p++] = (byte)(v & 0xff); buf[p++] = (byte)((v >> 8) & 0xff);
            buf[p++] = (byte)((v >> 16) & 0xff); buf[p++] = (byte)((v >> 24) & 0xff);
        }
        System.arraycopy(DESC, 0, buf, p, DESC.length);
        synchronized (writeLock) { uhid.write(buf); }
        // consume events in background (UHID_START etc)
        Thread t = new Thread(() -> {
            byte[] ev = new byte[4096];
            try {
                while (true) {
                    int n = uhid.read(ev);
                    if (n < 0) break;
                }
            } catch (IOException ignored) {}
        });
        t.setDaemon(true);
        t.start();
        System.out.println("UHID_CREATED");
    }

    static void report(boolean down, double x, double y) throws IOException {
        int hx = (int)Math.round(Math.max(0, Math.min(W, x)) * 32767.0 / W);
        int hy = (int)Math.round(Math.max(0, Math.min(H, y)) * 32767.0 / H);
        byte[] payload = new byte[6];
        payload[0] = 0x01; // report id
        payload[1] = (byte)(down ? 0x03 : 0x00); // tip switch | in range
        payload[2] = (byte)(hx & 0xff); payload[3] = (byte)((hx >> 8) & 0xff);
        payload[4] = (byte)(hy & 0xff); payload[5] = (byte)((hy >> 8) & 0xff);
        byte[] buf = new byte[6 + payload.length];
        int p = 0;
        buf[p++] = (byte)(UHID_INPUT2 & 0xff); buf[p++] = 0; buf[p++] = 0; buf[p++] = 0;
        buf[p++] = (byte)(payload.length & 0xff); buf[p++] = (byte)(payload.length >> 8);
        System.arraycopy(payload, 0, buf, p, payload.length);
        synchronized (writeLock) { uhid.write(buf); }
    }

    static void tap(double x, double y) throws Exception {
        report(true, x, y); Thread.sleep(70); report(false, x, y);
    }
    static void swipe(double x1, double y1, double x2, double y2, int ms) throws Exception {
        report(true, x1, y1);
        int steps = Math.max(8, ms / 12);
        for (int i = 1; i <= steps; i++) {
            double f = i / (double) steps;
            report(true, x1 + (x2 - x1) * f, y1 + (y2 - y1) * f);
            Thread.sleep(Math.max(1, ms / steps));
        }
        report(false, x2, y2);
    }
    static void longpress(double x, double y, int ms) throws Exception {
        report(true, x, y);
        Thread.sleep(ms);
        report(false, x, y);
    }

    public static void main(String[] args) throws Exception {
        create();
        ServerSocket ss = new ServerSocket(7777, 4, InetAddress.getByName("127.0.0.1"));
        System.out.println("LISTENING");
        while (true) {
            try (Socket s = ss.accept();
                 BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream()))) {
                String line;
                while ((line = r.readLine()) != null) {
                    line = line.trim();
                    if (line.isEmpty()) continue;
                    String[] c = line.split("\\s+");
                    try {
                        if (c[0].equals("tap")) {
                            tap(Double.parseDouble(c[1]), Double.parseDouble(c[2]));
                        } else if (c[0].equals("swipe")) {
                            swipe(Double.parseDouble(c[1]), Double.parseDouble(c[2]),
                                  Double.parseDouble(c[3]), Double.parseDouble(c[4]),
                                  Integer.parseInt(c[5]));
                        } else if (c[0].equals("longpress")) {
                            longpress(Double.parseDouble(c[1]), Double.parseDouble(c[2]),
                                      Integer.parseInt(c[3]));
                        } else if (c[0].equals("exit")) {
                            System.exit(0);
                        }
                        System.out.println("OK " + line);
                    } catch (Exception e) {
                        System.out.println("ERR " + line + " " + e);
                    }
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
    }
}
