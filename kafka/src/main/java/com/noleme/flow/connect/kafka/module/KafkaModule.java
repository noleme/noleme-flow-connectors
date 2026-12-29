package com.noleme.flow.connect.kafka.module;

import com.noleme.flow.connect.kafka.KafkaCluster;
import com.noleme.flow.connect.kafka.KafkaSession;
import com.noleme.flow.connect.kafka.slice.KafkaStreamAvailable;
import com.noleme.flow.connect.kafka.slice.KafkaStreamTopic;
import com.noleme.flow.connect.kafka.step.KafkaSendItem;
import com.noleme.flow.connect.kafka.step.KafkaSendItems;
import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.ModuleName;
import com.noleme.flow.connect.module.Pictogram;
import com.noleme.flow.connect.module.secret.SecretResolver;
import com.noleme.flow.connect.module.type.ConnectionType;
import com.noleme.flow.connect.module.type.NodeType;

import java.util.List;
import java.util.Optional;
import java.util.function.BiFunction;

/**
 * Topics of Kafka.
 *
 * @param connect reaches a cluster, for one run
 */
public record KafkaModule(BiFunction<KafkaCluster, SecretResolver, KafkaSession> connect) implements FlowModule<KafkaSession>
{
    public KafkaModule()
    {
        this(KafkaCluster::open);
    }

    @Override
    public ModuleName name()
    {
        return ModuleName.of(ModuleName.NOLEME, "kafka");
    }

    @Override
    public String description()
    {
        return "Reads the records of Kafka topics, once each, and sends new ones.";
    }

    @Override
    public Optional<Pictogram> pictogram()
    {
        return Optional.of(new Pictogram("M10.5 12a2.5 2.5 0 1 1-5 0 2.5 2.5 0 0 1 5 0zM10 4.5a2 2 0 1 1-4 0 2 2 0 0 1 4 0zM10 19.5a2 2 0 1 1-4 0 2 2 0 0 1 4 0zM19 7.5a2 2 0 1 1-4 0 2 2 0 0 1 4 0zM19 16.5a2 2 0 1 1-4 0 2 2 0 0 1 4 0zM8 6.5v3M8 14.5v3M10.2 10.8l5-2.4M10.2 13.2l5 2.4"));
    }

    @Override
    public Class<KafkaSession> needs()
    {
        return KafkaSession.class;
    }

    @Override
    public Optional<ConnectionType<KafkaSession, ?>> connection()
    {
        return Optional.of(new ConnectionType<>("A Kafka cluster", KafkaCluster.class, this.connect::apply));
    }

    @Override
    public List<NodeType<KafkaSession, ?>> types()
    {
        return List.of(
            NodeType.ofStream("available", "Streams the records that a topic holds when the run starts, in order of time", KafkaStreamAvailable.class, KafkaStreamAvailable::through),
            NodeType.ofEndlessStream("read", "Streams the records of a topic as they arrive, until the run is stopped", KafkaStreamTopic.class, KafkaStreamTopic::through),
            NodeType.of("send", "Sends an item as a record. Texts and bytes are sent as they are, anything else as JSON", KafkaSendItem.class),
            NodeType.of("send-all", "Sends all the items of a stream at once, which is much faster, and gives the number of items", KafkaSendItems.class)
        );
    }
}
