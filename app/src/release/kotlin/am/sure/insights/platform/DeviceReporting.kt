package am.sure.insights.platform

import am.sure.core.reporting.Reporting
import am.sure.core.session.PrivateStorage

internal fun deviceReporting(storage: PrivateStorage) = Reporting(storage)
