// The backend answered 503: it is overloaded or has no live replica. The client sees the same
// status as for the profile's own concurrency limit; the detail stays in the server log.
package cz.mzk.kramerius.searchprofile;

public final class BackendBusyException extends SearchException {

    public BackendBusyException(String message) {
        super(message);
    }

    @Override
    public int status() {
        return 503;
    }

    @Override
    public String clientMessage() {
        return "search backend busy, retry later";
    }
}
