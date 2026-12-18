package org.tuxotpub.booksmanager.publication.config

import org.springframework.boot.autoconfigure.condition.ConditionalOnThreading
import org.springframework.boot.grpc.server.autoconfigure.GrpcServerExecutorProvider
import org.springframework.boot.thread.Threading
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.task.VirtualThreadTaskExecutor

/**
 * Virtual threads for the gRPC server (`spring.threads.virtual.enabled`, which Boot itself applies to Tomcat and the
 * task executors but not to gRPC): every call's callbacks (`AuthorSyncGrpcService`, the interceptors) run on a new
 * virtual thread named `grpc-<n>` instead of grpc-java's cached platform thread pool. A [VirtualThreadTaskExecutor] is
 * no `ExecutorService`: nothing to shut down, the server's graceful shutdown drains the running calls. It is not a
 * bean of its own, so Boot's `applicationTaskExecutor` (which backs off on any `Executor` bean) stays.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnThreading(Threading.VIRTUAL)
class GrpcServerConfig {

    @Bean
    fun grpcServerExecutorProvider(): GrpcServerExecutorProvider {
        val executor = VirtualThreadTaskExecutor("grpc-")
        return GrpcServerExecutorProvider { executor }
    }
}
