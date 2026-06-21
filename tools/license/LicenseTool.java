import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

public final class LicenseTool {
    private static final String TOKEN_PREFIX = "AEM-LICENSE-v1";
    private static final String PRODUCT = "AiEarbudMemory";
    private static final String TIER = "Pro";
    private static final String SIGNATURE_ALGORITHM = "SHA256withECDSA";

    public static void main(String[] args) throws Exception {
        if (args.length == 0 || "--help".equals(args[0]) || "-h".equals(args[0])) {
            usage();
            return;
        }
        String command = args[0];
        Map<String, String> options = parseOptions(args);
        switch (command) {
            case "generate-keypair" -> generateKeypair(options);
            case "issue" -> issue(options);
            case "verify" -> verify(options);
            default -> {
                System.err.println("Unknown command: " + command);
                usage();
                System.exit(2);
            }
        }
    }

    private static void generateKeypair(Map<String, String> options) throws Exception {
        Path privateOut = Path.of(required(options, "private-out"));
        Path publicOut = Path.of(required(options, "public-out"));

        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair keyPair = generator.generateKeyPair();

        writeText(privateOut, pem("PRIVATE KEY", keyPair.getPrivate().getEncoded()));
        writeText(publicOut, Base64.getEncoder().encodeToString(keyPair.getPublic().getEncoded()) + System.lineSeparator());
        System.out.println("Generated private key: " + privateOut);
        System.out.println("Generated public key base64: " + publicOut);
        System.out.println("Set AEM_LICENSE_PUBLIC_KEY_BASE64 to the public key file contents when building release candidates.");
    }

    private static void issue(Map<String, String> options) throws Exception {
        PrivateKey privateKey = readPrivateKey(Path.of(required(options, "private-key")));
        String licenseId = options.getOrDefault("license-id", "aem-" + UUID.randomUUID());
        String subject = required(options, "subject");
        long issuedAt = parseLong(options.get("issued-at"), System.currentTimeMillis());
        Long notBefore = parseNullableLong(options.get("not-before"));
        Long expiresAt = parseNullableLong(options.get("expires-at"));

        String payloadJson = payloadJson(licenseId, subject, issuedAt, notBefore, expiresAt);
        String payloadBase64 = Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(payloadJson.getBytes(StandardCharsets.UTF_8));
        String signingInput = TOKEN_PREFIX + "." + payloadBase64;
        byte[] signatureBytes = sign(privateKey, signingInput.getBytes(StandardCharsets.UTF_8));
        String signatureBase64 = Base64.getUrlEncoder().withoutPadding().encodeToString(signatureBytes);
        String token = signingInput + "." + signatureBase64;

        String out = options.get("out");
        if (out == null || out.isBlank()) {
            System.out.println(token);
        } else {
            Path outPath = Path.of(out);
            writeText(outPath, token + System.lineSeparator());
            System.out.println("Wrote signed license token: " + outPath);
        }
    }

    private static void verify(Map<String, String> options) throws Exception {
        String publicKeyBase64 = readInlineOrFile(required(options, "public-key-base64"));
        String token = readInlineOrFile(required(options, "token")).trim();
        ECPublicKey publicKey = readPublicKey(publicKeyBase64);
        VerificationResult result = verifyToken(publicKey, token, System.currentTimeMillis());
        if (!result.success) {
            System.err.println(result.message);
            System.exit(1);
        }
        System.out.println(result.message);
    }

    private static VerificationResult verifyToken(ECPublicKey publicKey, String token, long now) throws Exception {
        String[] parts = token.split("\\.");
        if (parts.length != 3 || !TOKEN_PREFIX.equals(parts[0])) {
            return new VerificationResult(false, "Invalid token format.");
        }
        String signingInput = parts[0] + "." + parts[1];
        byte[] signatureBytes = Base64.getUrlDecoder().decode(parts[2]);
        Signature signature = Signature.getInstance(SIGNATURE_ALGORITHM);
        signature.initVerify(publicKey);
        signature.update(signingInput.getBytes(StandardCharsets.UTF_8));
        if (!signature.verify(signatureBytes)) {
            return new VerificationResult(false, "Signature verification failed.");
        }
        String payload = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
        String product = jsonString(payload, "product");
        String tier = jsonString(payload, "tier");
        String licenseId = jsonString(payload, "licenseId");
        Long notBefore = jsonLong(payload, "notBefore");
        Long expiresAt = jsonLong(payload, "expiresAt");
        if (!PRODUCT.equals(product)) return new VerificationResult(false, "Product mismatch.");
        if (!TIER.equalsIgnoreCase(tier)) return new VerificationResult(false, "Tier is not Pro.");
        if (licenseId == null || licenseId.isBlank()) return new VerificationResult(false, "Missing licenseId.");
        if (notBefore != null && now < notBefore) return new VerificationResult(false, "License is not yet valid.");
        if (expiresAt != null && expiresAt > 0L && now > expiresAt) return new VerificationResult(false, "License is expired.");
        return new VerificationResult(true, "License verified: " + licenseId);
    }

    private static byte[] sign(PrivateKey privateKey, byte[] input) throws Exception {
        Signature signature = Signature.getInstance(SIGNATURE_ALGORITHM);
        signature.initSign(privateKey);
        signature.update(input);
        return signature.sign();
    }

    private static String payloadJson(
        String licenseId,
        String subject,
        long issuedAt,
        Long notBefore,
        Long expiresAt
    ) {
        StringBuilder builder = new StringBuilder();
        builder.append('{');
        appendJsonString(builder, "product", PRODUCT);
        builder.append(',');
        appendJsonString(builder, "tier", TIER);
        builder.append(',');
        appendJsonString(builder, "licenseId", licenseId);
        builder.append(',');
        appendJsonString(builder, "subject", subject);
        builder.append(',');
        appendJsonLong(builder, "issuedAt", issuedAt);
        if (notBefore != null) {
            builder.append(',');
            appendJsonLong(builder, "notBefore", notBefore);
        }
        if (expiresAt != null) {
            builder.append(',');
            appendJsonLong(builder, "expiresAt", expiresAt);
        }
        builder.append('}');
        return builder.toString();
    }

    private static void appendJsonString(StringBuilder builder, String key, String value) {
        builder.append('"').append(key).append("\":\"").append(escapeJson(value)).append('"');
    }

    private static void appendJsonLong(StringBuilder builder, String key, long value) {
        builder.append('"').append(key).append("\":").append(value);
    }

    private static String escapeJson(String value) {
        StringBuilder escaped = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> escaped.append("\\\"");
                case '\\' -> escaped.append("\\\\");
                case '\b' -> escaped.append("\\b");
                case '\f' -> escaped.append("\\f");
                case '\n' -> escaped.append("\\n");
                case '\r' -> escaped.append("\\r");
                case '\t' -> escaped.append("\\t");
                default -> {
                    if (c < 0x20) {
                        escaped.append(String.format("\\u%04x", (int) c));
                    } else {
                        escaped.append(c);
                    }
                }
            }
        }
        return escaped.toString();
    }

    private static PrivateKey readPrivateKey(Path path) throws Exception {
        String text = Files.readString(path, StandardCharsets.UTF_8)
            .replace("-----BEGIN PRIVATE KEY-----", "")
            .replace("-----END PRIVATE KEY-----", "")
            .replaceAll("\\s+", "");
        byte[] bytes = Base64.getDecoder().decode(text);
        return KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(bytes));
    }

    private static ECPublicKey readPublicKey(String publicKeyBase64) throws Exception {
        byte[] bytes = Base64.getDecoder().decode(publicKeyBase64.trim().replaceAll("\\s+", ""));
        PublicKey publicKey = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(bytes));
        return (ECPublicKey) publicKey;
    }

    private static String pem(String label, byte[] bytes) {
        String body = Base64.getMimeEncoder(64, System.lineSeparator().getBytes(StandardCharsets.UTF_8))
            .encodeToString(bytes);
        return "-----BEGIN " + label + "-----" + System.lineSeparator() +
            body + System.lineSeparator() +
            "-----END " + label + "-----" + System.lineSeparator();
    }

    private static void writeText(Path path, String text) throws IOException {
        Path parent = path.getParent();
        if (parent != null) Files.createDirectories(parent);
        Files.writeString(path, text, StandardCharsets.UTF_8);
    }

    private static String readInlineOrFile(String value) throws IOException {
        if (value.startsWith("@")) {
            return Files.readString(Path.of(value.substring(1)), StandardCharsets.UTF_8);
        }
        return value;
    }

    private static Map<String, String> parseOptions(String[] args) {
        Map<String, String> options = new LinkedHashMap<>();
        for (int i = 1; i < args.length; i++) {
            String arg = args[i];
            if (!arg.startsWith("--")) {
                throw new IllegalArgumentException("Unexpected argument: " + arg);
            }
            String key = arg.substring(2);
            if (i + 1 >= args.length || args[i + 1].startsWith("--")) {
                throw new IllegalArgumentException("Missing value for --" + key);
            }
            options.put(key, args[++i]);
        }
        return options;
    }

    private static String required(Map<String, String> options, String key) {
        String value = options.get(key);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Missing --" + key);
        }
        return value;
    }

    private static long parseLong(String value, long defaultValue) {
        return value == null || value.isBlank() ? defaultValue : Long.parseLong(value);
    }

    private static Long parseNullableLong(String value) {
        return value == null || value.isBlank() ? null : Long.parseLong(value);
    }

    private static String jsonString(String json, String key) {
        String pattern = "\"" + key + "\"\\s*:\\s*\"";
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile(pattern + "((?:\\\\.|[^\"])*)\"").matcher(json);
        return matcher.find() ? matcher.group(1).replace("\\\"", "\"").replace("\\\\", "\\") : null;
    }

    private static Long jsonLong(String json, String key) {
        java.util.regex.Matcher matcher = java.util.regex.Pattern
            .compile("\"" + key + "\"\\s*:\\s*(-?\\d+)")
            .matcher(json);
        return matcher.find() ? Long.parseLong(matcher.group(1)) : null;
    }

    private static void usage() {
        System.out.println("""
            AiEarbudMemory offline license tool

            Commands:
              generate-keypair --private-out <private.pem> --public-out <public_base64.txt>
              issue --private-key <private.pem> --subject <label> [--license-id <id>] [--issued-at <ms>] [--not-before <ms>] [--expires-at <ms>] [--out <token.txt>]
              verify --public-key-base64 <base64|@file> --token <token|@file>

            Notes:
              - Keep private keys outside the repo and app.
              - Set AEM_LICENSE_PUBLIC_KEY_BASE64 to the public key file contents before building release candidates.
            """);
    }

    private record VerificationResult(boolean success, String message) {}
}
