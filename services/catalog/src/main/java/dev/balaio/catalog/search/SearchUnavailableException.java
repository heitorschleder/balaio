package dev.balaio.catalog.search;

/** OpenSearch could not be reached or failed on its side (I/O error or 5xx). */
public class SearchUnavailableException extends RuntimeException {

    public SearchUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
