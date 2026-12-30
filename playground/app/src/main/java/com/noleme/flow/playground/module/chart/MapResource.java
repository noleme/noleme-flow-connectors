package com.noleme.flow.playground.module.chart;

import com.noleme.flow.playground.api.Answer;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.util.Optional;

/** What the maps are drawn on, in the page. */
@Path("api/map")
public class MapResource
{
    private final Background background;

    MapResource(@ConfigProperty(name = "playground.modules.chart.map.tiles") Optional<String> tiles, @ConfigProperty(name = "playground.modules.chart.map.credit") Optional<String> credit)
    {
        this.background = new Background(tiles, credit);
    }

    @GET
    public Answer<Background> background()
    {
        return Answer.of(this.background);
    }

    /**
     * @param tiles the address of an image of the map, with {@code {z}}, {@code {x}} and {@code {y}}. Without it, the maps are empty
     * @param credit in HTML
     */
    public record Background(Optional<String> tiles, Optional<String> credit) {}
}
