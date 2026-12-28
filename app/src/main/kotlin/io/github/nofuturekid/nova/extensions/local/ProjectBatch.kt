package io.github.nofuturekid.nova.extensions.local

import io.github.nofuturekid.nova.data.model.Access
import io.github.nofuturekid.nova.data.model.ContainerStatus
import io.github.nofuturekid.nova.data.repository.ActionFailedException
import io.github.nofuturekid.nova.extensions.ExtensionData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal enum class ProjectOperation { Start, Stop }
internal sealed interface BatchResult {
    data object Finished : BatchResult
    data object Changed : BatchResult
    data class Failed(val name: String, val reason: String?) : BatchResult
}
internal data class Target(val id: String, val name: String, val status: ContainerStatus)
internal data class ProjectBatch(
    val serverId: String,
    val project: String,
    val operation: ProjectOperation,
    val targets: List<Target>,
)

// Mirror the Docker tab: paused containers can be resumed, only running ones can be stopped.
internal fun ExtensionData.plan(project: String?, operation: ProjectOperation): ProjectBatch? {
    if (dockerAccess == Access.Denied || project.isNullOrBlank() || containers == null) return null
    val targets = containers.filter { container ->
        container.composeProject?.trim() == project && when (operation) {
            ProjectOperation.Start -> container.status != ContainerStatus.Running
            ProjectOperation.Stop -> container.status == ContainerStatus.Running
        }
    }.map { Target(it.id, it.name, it.status) }
    if (targets.isEmpty() || targets.any { it.id.isBlank() } || targets.distinctBy { it.id }.size != targets.size) {
        return null
    }
    return ProjectBatch(serverId, project, operation, targets)
}

/** Recheck the reviewed list before starting. Never add a new target while a batch is running. */
internal suspend fun ProjectBatch.execute(
    latest: () -> ExtensionData,
    dispatch: suspend (Target) -> Unit,
): BatchResult {
    if (latest().plan(project, operation) != this) return BatchResult.Changed
    for (target in targets) {
        currentCoroutineContext().ensureActive()
        val data = latest()
        if (data.dockerAccess == Access.Denied || data.serverId != serverId) return BatchResult.Changed
        val current = data.containers?.singleOrNull { it.id == target.id } ?: return BatchResult.Changed
        if (current.name != target.name || current.status != target.status || current.composeProject?.trim() != project) {
            return BatchResult.Changed
        }
        try {
            dispatch(target)
            currentCoroutineContext().ensureActive()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            // Some transports report cancellation as an I/O failure.
            currentCoroutineContext().ensureActive()
            // Only action errors are intended for display, as in the Docker tab.
            val reason = (failure as? ActionFailedException)?.message?.takeIf { it.isNotBlank() }
            return BatchResult.Failed(target.name, reason)
        }
    }
    return BatchResult.Finished
}
