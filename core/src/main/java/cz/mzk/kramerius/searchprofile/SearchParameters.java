// Immutable multi-valued request parameters, decoupled from servlet and JAX-RS types so the core
// can move into Kramerius unchanged (see DESIGN.md, "Merging into Kramerius").
package cz.mzk.kramerius.searchprofile;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;

public final class SearchParameters {

    private final Map<String, List<String>> values;

    private SearchParameters(Map<String, List<String>> values) {
        this.values = values;
    }

    public static SearchParameters of(Map<String, ? extends List<String>> source) {
        Map<String, List<String>> copy = new LinkedHashMap<>();
        source.forEach((name, list) -> copy.put(name, List.copyOf(list)));
        return new SearchParameters(Collections.unmodifiableMap(copy));
    }

    public static SearchParameters fromArrays(Map<String, String[]> source) {
        Map<String, List<String>> copy = new LinkedHashMap<>();
        source.forEach((name, array) -> copy.put(name, List.of(array)));
        return new SearchParameters(Collections.unmodifiableMap(copy));
    }

    public Set<String> names() {
        return values.keySet();
    }

    public List<String> all(String name) {
        return values.getOrDefault(name, List.of());
    }

    /** The value of a single-valued parameter; more than one value is a client error. */
    public Optional<String> single(String name) throws InvalidSearchRequestException {
        List<String> list = all(name);
        if (list.size() > 1) {
            throw new InvalidSearchRequestException(
                    "parameter '" + name + "' must be given at most once, got " + list.size());
        }

        return list.stream().findFirst();
    }

    public SearchParameters without(String name) {
        Map<String, List<String>> copy = new LinkedHashMap<>(values);
        copy.remove(name);
        return new SearchParameters(Collections.unmodifiableMap(copy));
    }

    /** A copy with each value passed through {@code transform}; used for charset repair. */
    public SearchParameters mapValues(UnaryOperator<String> transform) {
        Map<String, List<String>> copy = new LinkedHashMap<>();
        values.forEach((name, list) -> {
            List<String> mapped = new ArrayList<>(list.size());
            list.forEach(value -> mapped.add(transform.apply(value)));
            copy.put(name, List.copyOf(mapped));
        });
        return new SearchParameters(Collections.unmodifiableMap(copy));
    }
}
