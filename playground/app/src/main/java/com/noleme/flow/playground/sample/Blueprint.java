package com.noleme.flow.playground.sample;

/**
 * What many flows do, as one that runs on the sample world, to start one's own from.
 *
 * @param name also a good one for the flow
 * @param title a few words, for people
 */
public record Blueprint(String name, String title, String yaml) {}
