// Base of the search failures a profile can report; each subclass fixes its HTTP status so the
// endpoint maps failures without inspecting them (DESIGN.md, "Contract").
package cz.mzk.kramerius.searchprofile;

public abstract class SearchException extends Exception {

    protected SearchException(String message) {
        super(message);
    }

    protected SearchException(String message, Throwable cause) {
        super(message, cause);
    }

    public abstract int status();

    /** What the client sees: the message, unless the detail must stay internal. */
    public String clientMessage() {
        return getMessage();
    }
}
