package in.aroha.bank;

import java.nio.ByteBuffer;
import java.security.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
class Factor {
    private final SecretKeySpec key;
    private final SecureRandom rng = new SecureRandom();
    Factor(@Value("${AROHA_KEY}") String encoded) {
        key = new SecretKeySpec(Base64.getDecoder().decode(encoded),"AES");
    }
    byte[] random(int length) {
        byte[] bytes = new byte[length];
        rng.nextBytes(bytes);
        return bytes;
    }
    byte[] protect(byte[] input, UUID owner, boolean encrypt) throws GeneralSecurityException {
        byte[] nonce = encrypt ? random(12) : Arrays.copyOf(input,12);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(encrypt ? Cipher.ENCRYPT_MODE : Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,nonce));
        cipher.updateAAD(owner.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        if (!encrypt) return cipher.doFinal(input,12,input.length-12);
        byte[] body = cipher.doFinal(input);
        return ByteBuffer.allocate(12+body.length).put(nonce).put(body).array();
    }
    // RFC 6238, six digits, 30-second steps.
    static String code(byte[] secret,long step) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA1");
        mac.init(new SecretKeySpec(secret,"HmacSHA1"));
        byte[] digest = mac.doFinal(ByteBuffer.allocate(8).putLong(step).array());
        int offset = digest[digest.length-1] & 15;
        int number = ByteBuffer.wrap(digest,offset,4).getInt() & Integer.MAX_VALUE;
        return String.format(Locale.ROOT,"%06d",number % 1000000);
    }
    // Accepts the current or previous step, for slow typing and small clock drift. Returns -1 when neither matches.
    static long match(byte[] secret,String code,long step) throws GeneralSecurityException {
        for(long candidate=step;candidate>=step-1;candidate--)
            if(code(secret,candidate).equals(code)) return candidate;
        return -1;
    }
}
