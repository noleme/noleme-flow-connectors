package com.noleme.flow.connect.kafka;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.noleme.flow.connect.module.settings.Limits;

import java.time.Duration;
import java.util.Optional;

/**
 * A topic, and how a step reads it.
 */
public record KafkaTopic(
    String topic,
    @JsonPropertyDescription("The consumer group. Kafka remembers what each group has read, and the next run continues from there. Give each flow its own: flows that share one also share the records, so each only gets some of them")
    String group,
    @JsonPropertyDescription("Where a new group starts: with the oldest records of the topic, or with those sent from now on") @JsonProperty(defaultValue = "EARLIEST") Start start,
    @JsonPropertyDescription("Maximum number of records to read in a run. The next run reads the others. If the flow groups them by time, it has to be more than a group holds") @Limits(min = 1) Optional<Integer> limit,
    @JsonPropertyDescription("Whether each record has the time when it was sent, for the steps that group or join by time. Turn it off to use a time that is in the data, with `flow.timed`")
    @JsonProperty(defaultValue = "true") boolean timed,
    @JsonPropertyDescription("How late a record can arrive and still be counted, when it's timed") @JsonProperty(defaultValue = "PT1M") Duration late,
    @JsonPropertyDescription("Maximum number of records processed at the same time. Records with the same key stay in order") @JsonProperty(defaultValue = "1") @Limits(min = 1, max = 64) int atOnce,
    @JsonPropertyDescription("Number of records to fetch at a time. Lower it when records are large: a few times as many are kept in memory, for each partition")
    @JsonProperty(defaultValue = "500") @Limits(min = 1, max = 10_000) int batch,
    @JsonPropertyDescription("How long to wait for a partition that has nothing new, before reading the others without it. Raise it if the flow joins topics by time")
    @JsonProperty(defaultValue = "PT1S") Duration idleAfter
) {
    public enum Start { EARLIEST, LATEST }
}
