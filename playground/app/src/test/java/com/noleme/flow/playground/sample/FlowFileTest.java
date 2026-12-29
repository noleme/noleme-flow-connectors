package com.noleme.flow.playground.sample;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlowFileTest
{
    @Test
    void isNextToTheApplicationOrInIt()
    {
        assertEquals("ours", FlowFile.read("src/test/resources/flows/ours.yml").name());
        assertTrue(FlowFile.read("flows/blueprints/files-to-database.yml").yaml().contains("steps:"));
        assertEquals("The configuration names a flow that isn't there: flows/nope.yml", assertThrows(IllegalStateException.class, () -> FlowFile.read("flows/nope.yml")).getMessage());
    }
}
