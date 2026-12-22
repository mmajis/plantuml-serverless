package com.nitor.plantuml.lambda.exception;

/** An error that maps to an HTTP status code; the message is the JSON response body. */
public abstract class StatusCodeException extends RuntimeException {

  public StatusCodeException() {
    super();
  }

  public StatusCodeException(String message) {
    super(message);
  }

  public StatusCodeException(String message, Throwable cause) {
    super(message, cause);
  }

  public abstract int getStatusCode();
}
