import net.legacylauncher.gradle.*

// Use lazy provider to avoid configuration-time evaluation
val versionProvider = providers.of(StdOutExecValueSource::class) {
    parameters {
        args("git", "describe", "--tags", "--always", "--match", "[0-9].*")
        failureResult = "detached"
    }
}

// resolve to a plain string: a Provider would be stringified as "valueof(...)" in dependency notations
project.version = versionProvider.get()
