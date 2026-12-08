// Restores UTF-8 form values that Tomcat decoded as ISO-8859-1. By the time the advice runs,
// XSSFilter has already parsed the body, so the decoding can't be changed, only undone.
// See DESIGN.md, "Body charset".
package cz.mzk.kramerius.searchprofile.agent;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

final class FormCharset {

    private FormCharset() {}

    /**
     * The UTF-8 reading of {@code value}'s ISO-8859-1 bytes, or {@code value} unchanged when that
     * is impossible (a char above U+00FF: the value was already decoded as UTF-8, e.g. from the
     * query string) or when the bytes are not valid UTF-8.
     */
    static String repair(String value) {
        for (int index = 0; index < value.length(); index++) {
            if (value.charAt(index) > 0xFF) {
                return value;
            }
        }

        byte[] bytes = value.getBytes(StandardCharsets.ISO_8859_1);
        try {
            return StandardCharsets.UTF_8
                    .newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException e) {
            return value;
        }
    }
}
