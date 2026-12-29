package com.noleme.flow.connect.module.internal.step;

import java.util.List;
import java.util.Optional;

/**
 * What the constructor of a step, or of what goes around it, is given, in its order.
 *
 * @param values empty for what its module needs, which only a run has
 */
public record Arguments(List<Optional<Object>> values) {}
