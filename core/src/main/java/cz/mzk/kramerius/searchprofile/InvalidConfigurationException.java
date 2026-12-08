// A profile definition in configuration.properties, or a profile plugin, is missing or malformed;
// raised at startup only.
package cz.mzk.kramerius.searchprofile;

public final class InvalidConfigurationException extends RuntimeException {

    public InvalidConfigurationException(String message) {
        super(message);
    }

    public InvalidConfigurationException(String message, Throwable cause) {
        super(message, cause);
    }
}
