package kubi.project

import kubi.framework.KubiDocument
import kubi.framework.ViewState

/** Everything a project file holds. */
data class KubiProject(val document: KubiDocument, val view: ViewState = ViewState())

/**
 * A project file could not be read or written.
 *
 * @property message plain wording for the user.
 * @property detail technical wording.
 */
class ProjectException(
    message: String,
    val detail: String,
    cause: Throwable? = null,
) : Exception(message, cause)
