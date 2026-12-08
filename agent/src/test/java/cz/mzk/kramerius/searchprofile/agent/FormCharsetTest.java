// FormCharset: undoes Tomcat's ISO-8859-1 body decoding, and leaves values it cannot be sure of.
package cz.mzk.kramerius.searchprofile.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class FormCharsetTest {

    @Test
    void restoresUtf8DecodedAsLatin1() {
        String mangled =
                new String(
                        "povodeň v Brně".getBytes(StandardCharsets.UTF_8),
                        StandardCharsets.ISO_8859_1);

        assertEquals("povodeň v Brně", FormCharset.repair(mangled));
    }

    @Test
    void keepsValueAlreadyDecodedAsUtf8() {
        assertEquals("povodeň", FormCharset.repair("povodeň")); // ň is above U+00FF
    }

    @Test
    void keepsLatin1ThatIsNotValidUtf8() {
        assertEquals("café", FormCharset.repair("café")); // lone 0xE9 is malformed UTF-8
    }

    @Test
    void keepsAscii() {
        assertEquals("kind:(article OR title)", FormCharset.repair("kind:(article OR title)"));
    }
}
