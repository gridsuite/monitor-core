/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.server.dto.processexecution;

import java.util.List;

/**
 * Request body expected by the pcc-min-server CSV export endpoint.
 *
 * @author khouloud Kessemtini {@literal <khouloud.kessemtini at rte-france.com>}
 */
public record PccMinCsvInfos(
    List<String> csvHeaders,
    String language
) { }
