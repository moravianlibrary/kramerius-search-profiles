// The checks every Solr profile applies to client values: no local parameters or macros, values
// from a fixed set, bounded integers, field lists. Profiles combine them with their own field
// lists (DESIGN.md, "Solr policy").
package cz.mzk.kramerius.searchprofile.solr;

import cz.mzk.kramerius.searchprofile.InvalidSearchRequestException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

public final class SolrParameterChecks {

    private static final Pattern LIST_SEPARATOR = Pattern.compile("[,\\s]+");

    private SolrParameterChecks() {}

    /**
     * Local params switch query parsers ({@code {!join fromIndex=…}}, {@code {!func}}); none may
     * pass. Macros ({@code ${…}}) are rejected too, although the backend forces expandMacros=false.
     */
    public static void rejectLocalParameters(String name, String value)
            throws InvalidSearchRequestException {
        if (value.contains("{!") || value.contains("_query_") || value.contains("${")) {
            throw new InvalidSearchRequestException(
                    "parameter '"
                            + name
                            + "' must not contain local parameters or macros"
                            + " ('{!', '_query_' or '${')");
        }
    }

    public static String oneOf(String name, String value, Set<String> allowed)
            throws InvalidSearchRequestException {
        if (!allowed.contains(value)) {
            throw new InvalidSearchRequestException(
                    "parameter '" + name + "' must be one of " + allowed + ", got '" + value + "'");
        }

        return value;
    }

    /** The value, unchanged, once it is an integer within {@code minimum..maximum}. */
    public static String bounded(String name, String value, int minimum, int maximum)
            throws InvalidSearchRequestException {
        try {
            int parsed = Integer.parseInt(value);
            if (parsed < minimum || parsed > maximum) {
                throw new InvalidSearchRequestException(
                        "parameter '"
                                + name
                                + "' must be in "
                                + minimum
                                + ".."
                                + maximum
                                + ", got "
                                + parsed);
            }
            return value;
        } catch (NumberFormatException e) {
            throw new InvalidSearchRequestException(
                    "parameter '" + name + "' must be an integer, got '" + value + "'");
        }
    }

    /** The items of a comma- or space-separated list, without empty ones. */
    public static List<String> split(String value) {
        List<String> items = new ArrayList<>();
        for (String item : LIST_SEPARATOR.split(value.trim())) {
            if (!item.isEmpty()) {
                items.add(item);
            }
        }
        return items;
    }
}
