package it.pagopa.posgw.common.exceptions

/** Exception thrown when an error occurs communicating with Node Forwarder */
class NodeForwarderClientException(message: String, cause: Throwable) :
    RuntimeException(message, cause)
