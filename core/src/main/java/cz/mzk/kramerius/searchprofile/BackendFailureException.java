// The backend behind a profile failed: unreachable, or an answer other than 200, 400 and 503. The
// client-facing message
// stays generic; the cause carries the detail for the server log.
package cz.mzk.kramerius.searchprofile;

public final class BackendFailureException extends SearchException {

    public BackendFailureException(String message, Throwable cause) {
        super(message, cause);
    }

    public BackendFailureException(String message) {
        super(message);
    }

    @Override
    public int status() {
        return 502;
    }

    @Override
    public String clientMessage() {
        return "search backend failed";
    }
}
