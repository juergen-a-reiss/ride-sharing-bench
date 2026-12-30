// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench

import org.springframework.boot.fromApplication
import org.springframework.boot.with

// ./gradlew bootTestRun — runs the app against a throwaway MongoDB container, without the
// minikube environment (security off is not set here: pass --args as needed). Data is lost
// on shutdown.
fun main(args: Array<String>) {
    fromApplication<RideSharingBenchApplication>().with(TestcontainersConfiguration::class).run(*args)
}
