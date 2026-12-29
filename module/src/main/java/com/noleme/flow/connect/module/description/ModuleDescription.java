package com.noleme.flow.connect.module.description;


import com.noleme.flow.connect.module.Pictogram;

import java.util.List;
import java.util.Optional;

/**
 * What a UI needs to show a module. All that it can assume of one is there.
 *
 * @param connection the one that its steps take, if a file can describe it
 */
public record ModuleDescription(
    String name,
    String description,
    Optional<Pictogram> pictogram,
    Optional<ConnectionDescription> connection,
    List<TypeDescription> types,
    List<WrapperDescription> wrappers
) {}
