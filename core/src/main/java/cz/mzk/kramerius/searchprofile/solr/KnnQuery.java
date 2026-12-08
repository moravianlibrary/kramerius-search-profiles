// Checks the client's `{!knn f=… topK=…}[…]` query: only a field, a bounded topK and a well-formed
// vector may appear, and the query is then sent as the client wrote it (DESIGN.md, "Why kNN is
// checked as a whole").
package cz.mzk.kramerius.searchprofile.solr;

import cz.mzk.kramerius.searchprofile.InvalidSearchRequestException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class KnnQuery {

    private static final String PREFIX = "{!knn";
    private static final Pattern SHAPE =
            Pattern.compile(
                    "\\{!knn((?:\\s+[A-Za-z]+=[^\\s}]+)*)\\s*\\}\\s*\\[(.*)\\]", Pattern.DOTALL);
    private static final Pattern LOCAL_PARAMETER = Pattern.compile("([A-Za-z]+)=([^\\s}]+)");

    private KnnQuery() {}

    /** Whether the client meant a kNN query; {@link #check} then decides if it is a valid one. */
    public static boolean isKnn(String query) {
        return query.trim().startsWith(PREFIX);
    }

    /** {@code vectorField} is the only field allowed, holding vectors of {@code dimension}. */
    public static void check(String query, String vectorField, int dimension, int maxTopK)
            throws InvalidSearchRequestException {
        // Not trimmed: Solr only reads local params at the very start of q.
        Matcher shape = SHAPE.matcher(query);
        if (!shape.matches()) {
            throw new InvalidSearchRequestException(
                    "malformed knn query, expected '{!knn f=<field> topK=<n>}[<floats>]'");
        }

        boolean hasField = false;
        Matcher parameter = LOCAL_PARAMETER.matcher(shape.group(1));
        while (parameter.find()) {
            String name = parameter.group(1);
            String value = parameter.group(2);
            if ("f".equals(name)) {
                requireVectorField(value, vectorField);
                hasField = true;
            } else if ("topK".equals(name)) {
                checkTopK(value, maxTopK);
            } else {
                throw new InvalidSearchRequestException(
                        "unsupported knn parameter '"
                                + name
                                + "', only 'f' and 'topK' are allowed");
            }
        }

        if (!hasField) {
            throw new InvalidSearchRequestException("knn query needs 'f=" + vectorField + "'");
        }
        checkVector(shape.group(2), dimension);
    }

    private static void requireVectorField(String value, String vectorField)
            throws InvalidSearchRequestException {
        if (!vectorField.equals(value)) {
            throw new InvalidSearchRequestException(
                    "knn field '" + value + "' is not allowed, expected '" + vectorField + "'");
        }
    }

    private static void checkTopK(String value, int maxTopK) throws InvalidSearchRequestException {
        try {
            int topK = Integer.parseInt(value);
            if (topK < 1 || topK > maxTopK) {
                throw new InvalidSearchRequestException(
                        "knn topK must be in 1.." + maxTopK + ", got " + topK);
            }
        } catch (NumberFormatException e) {
            throw new InvalidSearchRequestException(
                    "knn topK must be an integer, got '" + value + "'");
        }
    }

    private static void checkVector(String body, int dimension)
            throws InvalidSearchRequestException {
        String[] parts = body.split(",", -1);
        if (parts.length != dimension) {
            throw new InvalidSearchRequestException(
                    "knn vector must have " + dimension + " values, got " + parts.length);
        }

        for (int index = 0; index < dimension; index++) {
            checkComponent(parts[index].trim(), index);
        }
    }

    private static void checkComponent(String text, int index)
            throws InvalidSearchRequestException {
        try {
            if (!Float.isFinite(Float.parseFloat(text))) {
                throw new InvalidSearchRequestException(
                        "knn vector value " + index + " is not finite: '" + text + "'");
            }
        } catch (NumberFormatException e) {
            throw new InvalidSearchRequestException(
                    "knn vector value " + index + " is not a number: '" + text + "'");
        }
    }
}
