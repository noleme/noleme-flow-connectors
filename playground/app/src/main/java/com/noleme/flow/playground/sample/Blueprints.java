package com.noleme.flow.playground.sample;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithParentName;

import java.util.List;

/**
 * What the first page offers to start from, in its order.
 */
@ConfigMapping(prefix = "playground.blueprints")
interface Blueprints
{
    @WithParentName
    List<Listed> all();

    interface Listed
    {
        String title();

        /** That of its YAML. */
        String file();
    }
}
