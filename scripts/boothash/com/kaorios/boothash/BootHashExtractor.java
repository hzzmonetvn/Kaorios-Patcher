package com.kaorios.boothash;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.lang.reflect.Method;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.Security;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.security.spec.ECGenParameterSpec;
import java.util.Locale;

/**
 * Extracts the hardware TEE {@code verifiedBootHash} (32 bytes / 64 lowercase hex chars) from an
 * ephemeral EC attestation leaf certificate generated via {@code AndroidKeyStore}.
 *
 * Uses alias {@value #ALIAS} so Kaorios / TrickyStore / OMK keystore hooks bypass it and reach
 * the real TEE KeyMint/Keymaster instance directly.
 */
public final class BootHashExtractor {
    private static final String ALIAS = "trickystore_attestation_key";
    private static final String ATTESTATION_EXTENSION_OID = "1.3.6.1.4.1.11129.2.1.17";
    private static final String ZERO_HASH =
            "0000000000000000000000000000000000000000000000000000000000000000";
    private static final String EMPTY_SHA256 =
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";

    private static final int TAG_CLASS_UNIVERSAL = 0;
    private static final int TAG_CLASS_CONTEXT = 2;
    private static final int TAG_OCTET_STRING = 4;
    private static final int TAG_SEQUENCE = 16;
    private static final int TAG_ROOT_OF_TRUST = 704;
    private static final int INDEX_TEE_ENFORCED = 7;
    private static final int INDEX_VERIFIED_BOOT_HASH = 3;

    private static final char[] HEX_DIGITS = "0123456789abcdef".toCharArray();

    private BootHashExtractor() {}

    public static void main(String[] args) {
        boolean verbose = false;
        if (args != null) {
            for (String arg : args) {
                if ("--verbose".equals(arg) || "-v".equals(arg)) {
                    verbose = true;
                }
            }
        }
        try {
            ensureAndroidKeyStoreInstalled();
            String hash = probeTeeBootHash();
            if (isValidBootHash(hash)) {
                System.out.println(hash);
                System.out.flush();
                System.exit(0);
            }
            if (verbose) {
                System.err.println("verifiedBootHash unavailable or invalid");
                System.err.flush();
            }
            System.exit(1);
        } catch (Throwable t) {
            if (verbose) {
                System.err.println("BootHashExtractor failed: " + t.getClass().getSimpleName() + ": " + t.getMessage());
                t.printStackTrace(System.err);
                System.err.flush();
            }
            System.exit(1);
        }
    }

    private static void ensureAndroidKeyStoreInstalled() throws Exception {
        if (Security.getProvider("AndroidKeyStore") != null) {
            return;
        }
        String[] providers = new String[] {
                "android.security.keystore2.AndroidKeyStoreProvider",
                "android.security.keystore.AndroidKeyStoreProvider"
        };
        Throwable lastError = null;
        for (String className : providers) {
            try {
                Class<?> cls = Class.forName(className);
                Method install = cls.getDeclaredMethod("install");
                install.invoke(null);
                if (Security.getProvider("AndroidKeyStore") != null) {
                    return;
                }
            } catch (Throwable t) {
                lastError = t;
            }
        }
        if (lastError instanceof Exception) {
            throw (Exception) lastError;
        }
        throw new IllegalStateException("AndroidKeyStore provider could not be installed", lastError);
    }

    private static String probeTeeBootHash() throws Exception {
        KeyStore ks = null;
        try {
            ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            if (ks.containsAlias(ALIAS)) {
                ks.deleteEntry(ALIAS);
            }

            KeyPairGenerator kpg = KeyPairGenerator.getInstance(
                    KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore");
            KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                    ALIAS, KeyProperties.PURPOSE_SIGN | KeyProperties.PURPOSE_VERIFY)
                    .setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .setAttestationChallenge(new byte[32])
                    .build();
            kpg.initialize(spec);
            kpg.generateKeyPair();

            Certificate[] chain = ks.getCertificateChain(ALIAS);
            if (chain == null || chain.length == 0 || !(chain[0] instanceof X509Certificate)) {
                return null;
            }
            byte[] extValue = ((X509Certificate) chain[0]).getExtensionValue(ATTESTATION_EXTENSION_OID);
            return extractVerifiedBootHashFromExtension(extValue);
        } finally {
            if (ks != null) {
                try {
                    if (ks.containsAlias(ALIAS)) {
                        ks.deleteEntry(ALIAS);
                    }
                } catch (Throwable ignored) {
                    // Best-effort cleanup.
                }
            }
        }
    }

    /**
     * Parses an X.509 attestation extension value (DER-encoded {@code OCTET STRING} wrapping
     * {@code KeyDescription}) and returns the 64-char lowercase hex {@code verifiedBootHash}
     * from {@code teeEnforced[704].verifiedBootHash}, or {@code null} when absent or invalid.
     */
    public static String extractVerifiedBootHashFromExtension(byte[] extValue) {
        if (extValue == null || extValue.length == 0) {
            return null;
        }
        Tlv outer = readTlv(extValue, 0, extValue.length);
        if (outer == null || outer.end != extValue.length
                || outer.tagClass != TAG_CLASS_UNIVERSAL
                || outer.constructed
                || outer.tagNumber != TAG_OCTET_STRING) {
            return null;
        }

        Tlv keyDescription = readTlv(extValue, outer.valueStart, outer.end);
        if (keyDescription == null || keyDescription.end != outer.end
                || keyDescription.tagClass != TAG_CLASS_UNIVERSAL
                || !keyDescription.constructed
                || keyDescription.tagNumber != TAG_SEQUENCE) {
            return null;
        }

        Tlv teeEnforced = childAt(extValue, keyDescription.valueStart, keyDescription.end, INDEX_TEE_ENFORCED);
        if (teeEnforced == null
                || teeEnforced.tagClass != TAG_CLASS_UNIVERSAL
                || !teeEnforced.constructed
                || teeEnforced.tagNumber != TAG_SEQUENCE) {
            return null;
        }

        int pos = teeEnforced.valueStart;
        while (pos < teeEnforced.end) {
            Tlv entry = readTlv(extValue, pos, teeEnforced.end);
            if (entry == null) {
                return null;
            }
            if (entry.tagClass == TAG_CLASS_CONTEXT && entry.tagNumber == TAG_ROOT_OF_TRUST) {
                if (!entry.constructed) {
                    return null;
                }
                int rotStart = entry.valueStart;
                int rotEnd = entry.end;
                Tlv first = readTlv(extValue, rotStart, rotEnd);
                if (first == null) {
                    return null;
                }
                if (first.tagClass == TAG_CLASS_UNIVERSAL
                        && first.constructed
                        && first.tagNumber == TAG_SEQUENCE) {
                    rotStart = first.valueStart;
                    rotEnd = first.end;
                }
                Tlv hashTlv = childAt(extValue, rotStart, rotEnd, INDEX_VERIFIED_BOOT_HASH);
                if (hashTlv == null
                        || hashTlv.tagClass != TAG_CLASS_UNIVERSAL
                        || hashTlv.constructed
                        || hashTlv.tagNumber != TAG_OCTET_STRING
                        || (hashTlv.end - hashTlv.valueStart) != 32) {
                    return null;
                }
                String hex = toLowerHex(extValue, hashTlv.valueStart, 32);
                return isValidBootHash(hex) ? hex : null;
            }
            pos = entry.end;
        }
        return null;
    }

    public static boolean isValidBootHash(String value) {
        if (value == null) {
            return false;
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        if (normalized.length() != 64) {
            return false;
        }
        for (int i = 0; i < 64; i++) {
            char c = normalized.charAt(i);
            boolean isHex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f');
            if (!isHex) {
                return false;
            }
        }
        return !ZERO_HASH.equals(normalized) && !EMPTY_SHA256.equals(normalized);
    }

    private static String toLowerHex(byte[] buf, int offset, int length) {
        char[] out = new char[length * 2];
        for (int i = 0; i < length; i++) {
            int b = buf[offset + i] & 0xFF;
            out[i * 2] = HEX_DIGITS[b >>> 4];
            out[i * 2 + 1] = HEX_DIGITS[b & 0x0F];
        }
        return new String(out);
    }

    private static Tlv childAt(byte[] buf, int start, int limit, int targetIndex) {
        int pos = start;
        int idx = 0;
        while (pos < limit) {
            Tlv tlv = readTlv(buf, pos, limit);
            if (tlv == null) {
                return null;
            }
            if (idx == targetIndex) {
                return tlv;
            }
            idx++;
            pos = tlv.end;
        }
        return null;
    }

    private static Tlv readTlv(byte[] buf, int offset, int limit) {
        if (offset < 0 || offset >= limit || limit > buf.length) {
            return null;
        }
        int pos = offset;
        int first = buf[pos++] & 0xFF;
        int tagClass = (first >>> 6) & 0x03;
        boolean constructed = (first & 0x20) != 0;
        int tagNumber = first & 0x1F;

        if (tagNumber == 0x1F) {
            tagNumber = 0;
            int contBytes = 0;
            while (true) {
                if (pos >= limit || contBytes >= 4) {
                    return null;
                }
                int next = buf[pos++] & 0xFF;
                contBytes++;
                if (contBytes == 1 && next == 0x80) {
                    return null; // Non-canonical leading zero byte in high-tag-number form.
                }
                if (tagNumber > (Integer.MAX_VALUE >>> 7)) {
                    return null;
                }
                tagNumber = (tagNumber << 7) | (next & 0x7F);
                if ((next & 0x80) == 0) {
                    break;
                }
            }
        }

        if (pos >= limit) {
            return null;
        }
        int lenByte = buf[pos++] & 0xFF;
        int length;
        if ((lenByte & 0x80) == 0) {
            length = lenByte;
        } else {
            int numLenBytes = lenByte & 0x7F;
            if (numLenBytes == 0 || numLenBytes > 4 || pos + numLenBytes > limit) {
                return null; // Reject indefinite length (0x80) and overflow/truncation.
            }
            length = 0;
            for (int i = 0; i < numLenBytes; i++) {
                int b = buf[pos++] & 0xFF;
                if (length > (Integer.MAX_VALUE >>> 8)) {
                    return null;
                }
                length = (length << 8) | b;
            }
        }

        if (length < 0 || pos + length > limit) {
            return null;
        }
        return new Tlv(tagClass, constructed, tagNumber, pos, pos + length);
    }

    private static final class Tlv {
        final int tagClass;
        final boolean constructed;
        final int tagNumber;
        final int valueStart;
        final int end;

        Tlv(int tagClass, boolean constructed, int tagNumber, int valueStart, int end) {
            this.tagClass = tagClass;
            this.constructed = constructed;
            this.tagNumber = tagNumber;
            this.valueStart = valueStart;
            this.end = end;
        }
    }
}
