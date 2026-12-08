// The profile is at its concurrency limit; answering 503 sheds load instead of queueing onto Solr.
package cz.mzk.kramerius.searchprofile;

public final class ProfileBusyException extends SearchException {

    public ProfileBusyException(String profileName, int limit) {
        super(
                "profile '"
                        + profileName
                        + "' is busy ("
                        + limit
                        + " concurrent searches), retry later");
    }

    @Override
    public int status() {
        return 503;
    }
}
