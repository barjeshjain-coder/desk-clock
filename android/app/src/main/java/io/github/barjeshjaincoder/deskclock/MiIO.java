package io.github.barjeshjaincoder.deskclock;

import java.io.ByteArrayOutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Minimal client for Xiaomi's local "miIO" protocol (UDP 54321 on the home Wi-Fi), enough to
 * send one JSON command to a Mi device and read its reply. The device token (32 hex chars)
 * is the encryption key; nothing leaves the local network.
 *
 * Packet: 32-byte header [magic 0x2131][length][unknown][device id][stamp][16-byte md5 checksum]
 * followed by the AES-128-CBC encrypted JSON. key = md5(token), iv = md5(key + token),
 * checksum = md5(header[0..16] + token + encrypted).
 */
final class MiIO {
    private static final int PORT = 54321;
    private static final int TIMEOUT_MS = 2500;

    private MiIO() {}

    /** Sends {"id":id,"method":method,"params":params} and returns the decrypted JSON reply. */
    static String call(String ip, String tokenHex, String method, String paramsJson, int id) throws Exception {
        byte[] token = hex(tokenHex.trim());
        if (token.length != 16) throw new IllegalArgumentException("Token must be 32 hex characters");
        byte[] key = md5(token);
        byte[] iv = md5(concat(key, token));
        InetAddress addr = InetAddress.getByName(ip.trim());

        try (DatagramSocket sock = new DatagramSocket()) {
            sock.setSoTimeout(TIMEOUT_MS);

            // 1) Hello: learn the device id and its clock (stamp).
            byte[] hello = new byte[32];
            Arrays.fill(hello, (byte) 0xff);
            hello[0] = 0x21; hello[1] = 0x31; hello[2] = 0x00; hello[3] = 0x20;
            byte[] reply = exchange(sock, addr, hello);
            ByteBuffer hb = ByteBuffer.wrap(reply);
            int deviceId = hb.getInt(8);
            int stamp = hb.getInt(12);

            // 2) The command, encrypted.
            String json = "{\"id\":" + id + ",\"method\":\"" + method + "\",\"params\":" + paramsJson + "}";
            Cipher enc = Cipher.getInstance("AES/CBC/PKCS5Padding");
            enc.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
            byte[] body = enc.doFinal(json.getBytes(StandardCharsets.UTF_8));

            ByteBuffer pkt = ByteBuffer.allocate(32 + body.length);
            pkt.putShort((short) 0x2131).putShort((short) (32 + body.length)).putInt(0)
               .putInt(deviceId).putInt(stamp + 1);
            byte[] head16 = Arrays.copyOf(pkt.array(), 16);
            pkt.put(md5(concat(head16, token, body))).put(body);

            byte[] resp = exchange(sock, addr, pkt.array());
            if (resp.length <= 32) throw new IllegalStateException("Empty reply (wrong token?)");
            Cipher dec = Cipher.getInstance("AES/CBC/PKCS5Padding");
            dec.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
            byte[] plain;
            try {
                plain = dec.doFinal(Arrays.copyOfRange(resp, 32, resp.length));
            } catch (Exception e) {
                throw new IllegalStateException("Could not decrypt the reply: the token is probably wrong");
            }
            int n = plain.length;
            while (n > 0 && plain[n - 1] == 0) n--; // some firmwares pad with NULs
            return new String(plain, 0, n, StandardCharsets.UTF_8);
        }
    }

    private static byte[] exchange(DatagramSocket sock, InetAddress addr, byte[] data) throws Exception {
        byte[] buf = new byte[4096];
        for (int attempt = 0; ; attempt++) {
            sock.send(new DatagramPacket(data, data.length, addr, PORT));
            try {
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                sock.receive(p);
                return Arrays.copyOf(p.getData(), p.getLength());
            } catch (SocketTimeoutException e) {
                if (attempt >= 1) throw new IllegalStateException("No answer from " + addr.getHostAddress() + " (check the IP and that the phone is on the same Wi-Fi)");
            }
        }
    }

    private static byte[] md5(byte[] b) throws Exception { return MessageDigest.getInstance("MD5").digest(b); }

    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : parts) out.write(p, 0, p.length);
        return out.toByteArray();
    }

    private static byte[] hex(String s) {
        if (!s.matches("[0-9a-fA-F]*") || s.length() % 2 != 0) return new byte[0];
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) out[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        return out;
    }
}
