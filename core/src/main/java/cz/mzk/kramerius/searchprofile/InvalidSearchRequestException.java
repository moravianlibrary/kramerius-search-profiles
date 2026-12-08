// The request is outside the profile's policy, or Solr rejected its syntax: the client must fix it.
package cz.mzk.kramerius.searchprofile;

public final class InvalidSearchRequestException extends SearchException {

    public InvalidSearchRequestException(String message) {
        super(message);
    }

    @Override
    public int status() {
        return 400;
    }
}
