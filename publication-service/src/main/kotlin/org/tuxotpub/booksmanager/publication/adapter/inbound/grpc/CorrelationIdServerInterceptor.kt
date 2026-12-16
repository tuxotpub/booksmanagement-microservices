package org.tuxotpub.booksmanager.publication.adapter.inbound.grpc

import io.grpc.ForwardingServerCallListener.SimpleForwardingServerCallListener
import io.grpc.Metadata
import io.grpc.ServerCall
import io.grpc.ServerCallHandler
import io.grpc.ServerInterceptor
import org.slf4j.MDC
import org.springframework.grpc.server.GlobalServerInterceptor
import org.springframework.stereotype.Component
import org.tuxotpub.booksmanager.common.logging.CorrelationIdFilter

/**
 * The gRPC counterpart of the common `CorrelationIdFilter`: puts the caller's `x-request-id` metadata (author-service
 * sends its outbox event id) into the logging MDC (`correlationId`), or a new id if it is missing or unsafe.
 * gRPC calls a listener's callbacks on executor threads, so the MDC is set around each of them, not once per call.
 */
@Component
@GlobalServerInterceptor
class CorrelationIdServerInterceptor : ServerInterceptor {

    companion object {
        val REQUEST_ID: Metadata.Key<String> =
            Metadata.Key.of(
                CorrelationIdFilter.HEADER.lowercase(),
                Metadata.ASCII_STRING_MARSHALLER
            )
    }

    override fun <ReqT, RespT> interceptCall(
        call: ServerCall<ReqT, RespT>,
        headers: Metadata,
        next: ServerCallHandler<ReqT, RespT>
    ): ServerCall.Listener<ReqT> {
        val correlationId = CorrelationIdFilter.correlationId(headers.get(REQUEST_ID))
        fun <T> withMdc(block: () -> T): T =
            MDC.putCloseable(CorrelationIdFilter.MDC_KEY, correlationId).use { block() }

        val listener = withMdc { next.startCall(call, headers) }
        return object : SimpleForwardingServerCallListener<ReqT>(listener) {
            override fun onMessage(message: ReqT) = withMdc { super.onMessage(message) }
            override fun onHalfClose() = withMdc { super.onHalfClose() }
            override fun onCancel() = withMdc { super.onCancel() }
            override fun onComplete() = withMdc { super.onComplete() }
            override fun onReady() = withMdc { super.onReady() }
        }
    }
}
