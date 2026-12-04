// SPDX-License-Identifier: Apache-2.0
// Portable recovery probe: input is a bounded decrypted bundle on stdin only.
// It has no filesystem/DPAPI/signing-directory inputs and never exports a key.
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.Certificate;
import java.util.*;

class SigningRecoveryProbe {
    private static byte[] part(DataInputStream in, int maximum) throws IOException {
        int size = in.readInt();
        if (size < 1 || size > maximum) throw new IOException();
        byte[] bytes = in.readNBytes(size);
        if (bytes.length != size) throw new EOFException();
        return bytes;
    }
    private static String sha(byte[] bytes) throws GeneralSecurityException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
    public static void main(String[] args) {
        byte[] storeBytes=null, passwordBytes=null, certificateBytes=null, metadata=null, nonce=null;
        char[] password=null;
        PrivateKey privateKey=null;
        boolean failed=false;
        try {
            if (args.length != 2 || !args[0].matches("[a-z][a-z0-9._-]{1,63}") || !args[1].matches("[a-f0-9]{64}")) throw new IOException();
            var input=new DataInputStream(System.in);
            if (!Arrays.equals(input.readNBytes(8), "RTSKB001".getBytes(StandardCharsets.US_ASCII))) throw new IOException();
            storeBytes=part(input,1048576);passwordBytes=part(input,1024);certificateBytes=part(input,16384);metadata=part(input,16384);
            if (input.read()!=-1) throw new IOException();
            password=new char[passwordBytes.length];
            for(int i=0;i<password.length;i++) {
                int value=Byte.toUnsignedInt(passwordBytes[i]);
                if(value<33 || value>126)throw new IOException();
                password[i]=(char)value;
            }
            if (!sha(certificateBytes).equals(args[1])) throw new GeneralSecurityException();
            KeyStore store=KeyStore.getInstance("PKCS12");
            store.load(new ByteArrayInputStream(storeBytes),password);
            if(store.size()!=1 || !store.isKeyEntry(args[0]))throw new GeneralSecurityException();
            Certificate certificate=store.getCertificate(args[0]);
            if(certificate==null || !Arrays.equals(certificate.getEncoded(),certificateBytes))throw new GeneralSecurityException();
            var key=store.getKey(args[0],password);
            if(!(key instanceof PrivateKey) || !"RSA".equals(key.getAlgorithm()))throw new GeneralSecurityException();
            privateKey=(PrivateKey)key;
            nonce=new byte[64];new SecureRandom().nextBytes(nonce);
            byte[] domain="RetrOS local signing recovery proof v1\0".getBytes(StandardCharsets.US_ASCII);
            Signature signer=Signature.getInstance("SHA256withRSA");signer.initSign(privateKey);signer.update(domain);signer.update(nonce);
            byte[] signature=signer.sign();
            Signature verifier=Signature.getInstance("SHA256withRSA");verifier.initVerify(certificate);verifier.update(domain);verifier.update(nonce);
            if(!verifier.verify(signature))throw new GeneralSecurityException();
            nonce[0]^=1;verifier.initVerify(certificate);verifier.update(domain);verifier.update(nonce);
            if(verifier.verify(signature))throw new GeneralSecurityException();
            Arrays.fill(signature,(byte)0);
            System.out.println("{\"passed\":true,\"certificateSha256\":\""+args[1]+"\",\"privateKeyUsable\":true,\"freshChallengeVerified\":true,\"changedChallengeRejected\":true,\"dpapiUsed\":false,\"filesystemKeyInputUsed\":false}");
        } catch(Throwable failure) {
            // Provider/parser exceptions may include input data; do not log them.
            System.err.println("Signing recovery verification failed.");
            failed=true;
        } finally {
            for(byte[] bytes:new byte[][]{storeBytes,passwordBytes,certificateBytes,metadata,nonce})if(bytes!=null)Arrays.fill(bytes,(byte)0);
            if(password!=null)Arrays.fill(password,'\0');
            if(privateKey!=null)try{privateKey.destroy();}catch(Exception ignored){}
        }
        if(failed)System.exit(1);
    }
}
