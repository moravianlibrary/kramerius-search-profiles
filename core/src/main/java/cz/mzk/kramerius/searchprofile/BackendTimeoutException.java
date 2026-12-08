// The backend took longer than the profile's timeout. 504, not 502: the backend is slow, not
// broken,
// so the client may retry with a smaller request. The detail stays in the server log.
package cz.mzk.kramerius.searchprofile;

public final class BackendTimeoutException extends SearchException {

    public BackendTimeoutException(String message, Throwable cause) {
        super(message, cause);
    }

    @Override
    public int status() {
        return 504;
    }

    @Override
    public String clientMessage() {
        return "search backend timed out";
    }
}
