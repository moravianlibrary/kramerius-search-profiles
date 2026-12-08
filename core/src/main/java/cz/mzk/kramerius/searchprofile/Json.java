// The two JSON string operations the endpoint needs. Responses are otherwise passed through from
// Solr untouched, so a JSON library would be a dependency for two small methods (DESIGN.md,
// "Contract").
package cz.mzk.kramerius.searchprofile;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class Json {

    private static final Pattern ERROR_MESSAGE =
            Pattern.compile("\"msg\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");

    private Json() {}

    public static String quote(String value) {
        StringBuilder builder = new StringBuilder(value.length() + 2).append('"');
        for (char character : value.toCharArray()) {
            switch (character) {
                case '"':
                    builder.append("\\\"");
                    break;
                case '\\':
                    builder.append("\\\\");
                    break;
                case '\n':
                    builder.append("\\n");
                    break;
                case '\r':
                    builder.append("\\r");
                    break;
                case '\t':
                    builder.append("\\t");
                    break;
                default:
                    if (character < 0x20) {
                        builder.append(String.format("\\u%04x", (int) character));
                    } else {
                        builder.append(character);
                    }
            }
        }
        return builder.append('"').toString();
    }

    /** The first {@code "msg"} string of a Solr error body, unescaped. */
    public static Optional<String> errorMessage(String solrErrorBody) {
        Matcher matcher = ERROR_MESSAGE.matcher(solrErrorBody);
        if (!matcher.find()) {
            return Optional.empty();
        }

        return Optional.of(unescape(matcher.group(1)));
    }

    private static String unescape(String escaped) {
        StringBuilder builder = new StringBuilder(escaped.length());
        for (int index = 0; index < escaped.length(); index++) {
            char character = escaped.charAt(index);
            if (character != '\\' || index + 1 >= escaped.length()) {
                builder.append(character);
                continue;
            }

            char next = escaped.charAt(++index);
            if (next != 'u') {
                builder.append(escapedCharacter(next));
                continue;
            }

            if (index + 4 < escaped.length()) {
                builder.append(
                        (char) Integer.parseInt(escaped.substring(index + 1, index + 5), 16));
                index += 4;
            }
        }
        return builder.toString();
    }

    /** The character a two-character escape such as {@code \n} stands for. */
    private static char escapedCharacter(char next) {
        switch (next) {
            case 'n':
                return '\n';
            case 'r':
                return '\r';
            case 't':
                return '\t';
            case 'b':
                return '\b';
            case 'f':
                return '\f';
            default:
                return next;
        }
    }
}
