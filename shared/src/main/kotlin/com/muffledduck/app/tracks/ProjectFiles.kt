package com.muffledduck.app.tracks

import com.muffledduck.app.projects.ProjectStore
import com.muffledduck.app.projects.SafetyCopy
import java.io.File

class ProjectFiles internal constructor(
    internal val folder: File,
    internal val store: ProjectStore,
    private val safety: SafetyCopy?,
    private val log: (String) -> Unit,
)
