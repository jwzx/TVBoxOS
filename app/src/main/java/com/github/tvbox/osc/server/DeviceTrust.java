package com.github.tvbox.osc.server;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.LinkedHashMap;
import java.util.Map;

import okio.ByteString;

/** 两端只交换公钥。设备身份随安装保留，网络地址只用于定位。 */
public final class DeviceTrust {
    public static final int MAX_PEERS = 32;
    public interface Storage {
        String read() throws IOException;
        void write(String data) throws IOException;
    }

    public static final class Peer {
        public final String key, id, name, host;

        public Peer(String key, String name, String host) {
            this.key = key;
            this.id = fingerprint(key);
            this.name = name;
            this.host = host;
        }
    }

    private final Storage storage;
    private final Map<String, Peer> phones = new LinkedHashMap<>();
    private final Map<String, Peer> televisions = new LinkedHashMap<>();
    private volatile String publicKey;
    private volatile PrivateKey privateKey;

    public DeviceTrust(Storage storage) throws IOException {
        this.storage = storage;
        String text = storage.read();
        if (text == null) return;
        JsonObject data = new JsonParser().parse(text).getAsJsonObject();
        publicKey = data.get("public").getAsString();
        encodedPrivate = data.get("private").getAsString();
        load(data.getAsJsonObject("phones"), phones);
        load(data.getAsJsonObject("televisions"), televisions);
    }

    private String encodedPrivate;

    private static void load(JsonObject data, Map<String, Peer> target) {
        for (Map.Entry<String, JsonElement> entry : data.entrySet()) {
            JsonObject item = entry.getValue().getAsJsonObject();
            Peer peer = new Peer(item.get("key").getAsString(), item.get("name").getAsString(),
                    item.get("host").getAsString());
            target.put(peer.id, peer);
        }
    }

    private static JsonObject encode(Map<String, Peer> peers) {
        JsonObject result = new JsonObject();
        for (Peer peer : peers.values()) {
            JsonObject row = new JsonObject();
            row.addProperty("key", peer.key);
            row.addProperty("name", peer.name);
            row.addProperty("host", peer.host);
            result.add(peer.id, row);
        }
        return result;
    }

    // 只在首次配对的工作线程生成密钥，不占用首页或设备列表的主线程。
    private final Object keyLock = new Object();

    public String key() throws GeneralSecurityException, IOException {
        synchronized (keyLock) {
            if (publicKey == null) {
                KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
                generator.initialize(2048);
                KeyPair generated = generator.generateKeyPair();
                String pub = ByteString.of(generated.getPublic().getEncoded()).base64();
                String secret = ByteString.of(generated.getPrivate().getEncoded()).base64();
                synchronized (this) {
                    write(pub, secret, phones, televisions);
                    encodedPrivate = secret;
                    privateKey = generated.getPrivate();
                    publicKey = pub;
                }
            }
            return publicKey;
        }
    }

    public String id() {
        return publicKey == null ? "" : fingerprint(publicKey);
    }

    public static String fingerprint(String key) {
        return ByteString.encodeUtf8(key).sha256().hex();
    }

    private static byte[] decode(String text) throws GeneralSecurityException {
        ByteString bytes = text == null || text.length() > 4096 ? null : ByteString.decodeBase64(text);
        if (bytes == null || !bytes.base64().equals(text)) throw new GeneralSecurityException();
        return bytes.toByteArray();
    }

    public static PublicKey parseKey(String value) throws GeneralSecurityException {
        if (value == null || value.length() > 512) throw new GeneralSecurityException();
        PublicKey key = KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(decode(value)));
        if (((RSAPublicKey) key).getModulus().bitLength() != 2048) throw new GeneralSecurityException();
        return key;
    }

    public String sign(String text) throws GeneralSecurityException {
        synchronized (keyLock) {
            if (privateKey == null) {
                privateKey = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(decode(encodedPrivate)));
            }
        }
        Signature signature = Signature.getInstance("SHA256withRSA");
        signature.initSign(privateKey);
        signature.update(text.getBytes(StandardCharsets.UTF_8));
        return ByteString.of(signature.sign()).base64();
    }

    public static boolean verify(String key, String text, String proof) throws GeneralSecurityException {
        Signature signature = Signature.getInstance("SHA256withRSA");
        signature.initVerify(parseKey(key));
        signature.update(text.getBytes(StandardCharsets.UTF_8));
        return signature.verify(decode(proof));
    }

    private void write(String pub, String secret, Map<String, Peer> mobile, Map<String, Peer> tv) throws IOException {
        JsonObject data = new JsonObject();
        data.addProperty("public", pub);
        data.addProperty("private", secret);
        data.add("phones", encode(mobile));
        data.add("televisions", encode(tv));
        storage.write(data.toString());
    }

    public synchronized Map<String, Peer> phones() { return new LinkedHashMap<>(phones); }
    public synchronized Map<String, Peer> televisions() { return new LinkedHashMap<>(televisions); }

    public synchronized Peer at(String host) {
        for (Peer peer : televisions.values()) if (peer.host.equals(host)) return peer;
        return null;
    }

    synchronized boolean phone(String id, Peer value) {
        return update(phones, id, value);
    }

    public synchronized boolean television(String id, Peer value) {
        return update(televisions, id, value);
    }

    private boolean update(Map<String, Peer> target, String id, Peer value) {
        if (publicKey == null) return value == null;
        Map<String, Peer> copy = new LinkedHashMap<>(target);
        if (id == null) copy.clear();
        else if (value == null) copy.remove(id);
        else {
            if (target == televisions) {
                // DHCP 可能把旧地址分给另一台电视。保留原设备的公钥和别名，等待重新发现。
                Peer previous = at(value.host);
                if (previous != null && !previous.id.equals(id)) {
                    copy.put(previous.id, new Peer(previous.key, previous.name, previous.id));
                }
            }
            copy.put(id, value);
        }
        if (copy.size() > MAX_PEERS) return false;
        try {
            write(publicKey, encodedPrivate, target == phones ? copy : phones,
                    target == televisions ? copy : televisions);
        } catch (IOException | RuntimeException failed) {
            return false;
        }
        target.clear();
        target.putAll(copy);
        return true;
    }
}
