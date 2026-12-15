package org.tuxotpub.booksmanager.publication

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

@SpringBootApplication
class PublicationServiceApplication

fun main(args: Array<String>) {
    runApplication<PublicationServiceApplication>(*args)
}
