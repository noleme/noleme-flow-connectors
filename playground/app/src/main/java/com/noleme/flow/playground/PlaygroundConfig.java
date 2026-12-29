package com.noleme.flow.playground;

import com.noleme.flow.connect.module.FlowModule;
import com.noleme.flow.connect.module.graph.FlowTypes;
import com.noleme.flow.connect.module.secret.CompositeSecretResolver;
import com.noleme.flow.connect.module.secret.DirectorySecretResolver;
import com.noleme.flow.connect.module.secret.EnvironmentSecretResolver;
import com.noleme.flow.connect.module.secret.SecretResolver;
import com.noleme.flow.connect.module.variable.VariableProvider;
import com.noleme.flow.connect.module.variable.VariableRegistry;
import com.noleme.flow.playground.engine.access.People;
import com.noleme.flow.playground.engine.access.PeopleStore;
import com.noleme.flow.playground.engine.access.Role;
import com.noleme.flow.playground.engine.access.RoleMapping;
import com.noleme.flow.playground.engine.access.key.ApiKeyStore;
import com.noleme.flow.playground.engine.access.key.ApiKeys;
import com.noleme.flow.playground.engine.activation.HistoryProperties;
import com.noleme.flow.playground.engine.activation.value.SqlValueStore;
import com.noleme.flow.playground.engine.activation.value.ValueStore;
import com.noleme.flow.playground.engine.activation.watch.Meters;
import com.noleme.flow.playground.engine.chat.ChatProperties;
import com.noleme.flow.playground.engine.chat.Chats;
import com.noleme.flow.playground.engine.chat.assistant.Assistant;
import com.noleme.flow.playground.engine.chat.assistant.ChatModel;
import com.noleme.flow.playground.engine.chat.assistant.ModelAssistant;
import com.noleme.flow.playground.engine.flow.FlowProperties;
import com.noleme.flow.playground.engine.flow.FlowStore;
import com.noleme.flow.playground.engine.flow.Flows;
import com.noleme.flow.playground.engine.library.CustomModules;
import com.noleme.flow.playground.engine.look.Look;
import com.noleme.flow.playground.engine.look.LookProperties;
import com.noleme.flow.playground.engine.measure.store.MeasureStore;
import com.noleme.flow.playground.engine.measure.store.SqlMeasureStore;
import com.noleme.flow.playground.engine.workspace.ProvisionedConnections;
import com.noleme.flow.playground.engine.workspace.WorkspaceStore;
import com.noleme.flow.playground.engine.workspace.Workspaces;
import com.noleme.flow.playground.storage.Database;
import io.agroal.api.AgroalDataSource;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.config.MeterFilter;
import io.micrometer.core.instrument.distribution.DistributionStatisticConfig;
import io.quarkus.agroal.DataSource;
import io.quarkus.arc.All;
import io.quarkus.arc.InjectableInstance;
import io.quarkus.runtime.Startup;
import io.quarkus.vertx.http.HttpServer;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Disposes;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;
import org.eclipse.microprofile.config.Config;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.DoubleStream;

/**
 * Makes what only needs its dependencies.
 */
final class PlaygroundConfig
{
    /**
     * The types of steps that flows can use: those of the modules that are in the class path, and in the folder of whoever runs it.
     *
     * @param config whether each is enabled, by its name as in files. One that says nothing is
     * @param variables those of the application. The modules have theirs
     */
    @Produces
    @Singleton
    FlowTypes types(
        Config config,
        @ConfigProperty(name = "playground.custom-modules") Path custom,
        @All List<VariableProvider> variables
    ) throws IOException
    {
        var modules = CustomModules.with(FlowModule.all(), custom).stream()
            .filter(module -> config.getOptionalValue("playground.modules." + module.name().inFiles() + ".enabled", Boolean.class).orElse(true))
            .toList();
        return new FlowTypes(modules, variables);
    }

    /** All that settings can use, for who needs one elsewhere than in a flow. */
    @Produces
    @Singleton
    VariableRegistry variables(FlowTypes types)
    {
        return types.variables();
    }

    @Produces
    @Singleton
    Flows flows(FlowStore store, FlowTypes types, Workspaces workspaces, SecretResolver secrets, FlowProperties properties)
    {
        return new Flows(store, types, workspaces, secrets, properties);
    }

    @Produces
    @Singleton
    Workspaces workspaces(WorkspaceStore store, FlowTypes types, ProvisionedConnections provisioned)
    {
        return new Workspaces(store, types, provisioned.all());
    }

    /** @param local those of the services of compose.yaml, which hold nothing secret. None without application-dev.yaml */
    @Produces
    @Singleton
    SecretResolver secrets(
        @ConfigProperty(name = "playground.secrets.prefix") String prefix,
        @ConfigProperty(name = "playground.secrets.directory") Path directory,
        @ConfigProperty(name = "playground.secrets.local") Optional<Map<String, String>> local
    )
    {
        return new CompositeSecretResolver(List.of(new EnvironmentSecretResolver(prefix), new DirectorySecretResolver(directory), key -> local.map(all -> all.get(key))));
    }

    @Produces
    @Singleton
    People people(PeopleStore store, WorkspaceStore workspaces)
    {
        return new People(store, workspaces);
    }

    @Produces
    @Singleton
    ApiKeys keys(ApiKeyStore store, People people, @ConfigProperty(name = "playground.login.keys.max-validity") Duration maxValidity)
    {
        return new ApiKeys(store, people, maxValidity);
    }

    /** What gives a role in the application to those who sign in. */
    @Produces
    @Singleton
    RoleMapping roles(
        @ConfigProperty(name = "playground.login.enabled") boolean isLogin,
        @ConfigProperty(name = "playground.login.roles.admin") Optional<List<String>> admin,
        @ConfigProperty(name = "playground.login.roles.operator") Optional<List<String>> operator,
        @ConfigProperty(name = "playground.login.roles.viewer") Optional<List<String>> viewer,
        @ConfigProperty(name = "playground.login.roles.caller") Optional<List<String>> caller
    )
    {
        if (isLogin && admin.isEmpty())
            throw new IllegalStateException("With a login, playground.login.roles.admin tells who is an admin: a role of the identity provider, an email, or * for everyone");
        return new RoleMapping(Map.of(Role.ADMIN, admin.orElse(List.of()), Role.OPERATOR, operator.orElse(List.of()), Role.VIEWER, viewer.orElse(List.of()), Role.CALLER, caller.orElse(List.of())));
    }

    @Produces
    @Singleton
    MeterFilter steps()
    {
        return Meters.byStep();
    }

    /** For percentiles. Each bucket is a series for each path: only the metrics that a dashboard has percentiles of have some. */
    @Produces
    @Singleton
    MeterFilter timesOfRequests()
    {
        var ends = DoubleStream.of(0.01, 0.025, 0.05, 0.1, 0.25, 0.5, 1, 2.5, 5, 10, 30).map(seconds -> seconds * 1e9).toArray();
        return new MeterFilter() {
            @Override
            public DistributionStatisticConfig configure(Meter.Id id, DistributionStatisticConfig config)
            {
                return id.getName().equals("http.server.requests") ? DistributionStatisticConfig.builder().serviceLevelObjectives(ends).build().merge(config) : config;
            }
        };
    }

    /** Any other place for what the runs measure takes this one's. */
    @Produces
    @Singleton
    MeasureStore measures(Database database)
    {
        return new SqlMeasureStore(database);
    }

    /** Any other place for what the runs keep takes this one's. */
    @Produces
    @ApplicationScoped
    ValueStore values(Database database, HistoryProperties history)
    {
        return new SqlValueStore(database, new ValueStore.Room(history.maxItems(), history.maxCharts(), history.maxBytes()));
    }

    @Produces
    @Singleton
    Look look(LookProperties properties)
    {
        return new Look(properties, Look::isPublic);
    }

    /** The key of its model can be in a variable of its own: flows only reach those whose names have the prefix. */
    @Produces
    @Startup
    @ApplicationScoped
    Assistant assistant(
        ChatProperties properties,
        SecretResolver secrets,
        @ConfigProperty(name = "quarkus.mcp.server.server-info.instructions") String format,
        @ConfigProperty(name = "quarkus.mcp.server.http.root-path") String path,
        @ConfigProperty(name = "quarkus.http.port") int port,
        HttpServer server
    )
    {
        var model = ChatModel.of(properties);
        var keys = new CompositeSecretResolver(List.of(name -> Optional.ofNullable(System.getenv(name)).filter(key -> !key.isBlank()), secrets));
        var words = properties.instructions() + "\n\n" + format;
        /* The dev mode forgets the port once it has reloaded: the server is still open, and doesn't tell it again */
        Supplier<URI> tools = () -> URI.create("http://127.0.0.1:" + (server.getPort() > 0 ? server.getPort() : port) + path);
        return new ModelAssistant(() -> model.open(keys), properties, words, tools);
    }

    void close(@Disposes Assistant assistant)
    {
        assistant.close();
    }

    @Produces
    @Singleton
    Chats chats(Assistant assistant, ChatProperties properties)
    {
        return new Chats(assistant, properties);
    }

    /** Only the datasource that was chosen can be asked for: the other one isn't active. */
    @Produces
    @Singleton
    Database database(
        @ConfigProperty(name = "playground.database") Database.Kind kind,
        @DataSource("sqlite") InjectableInstance<AgroalDataSource> sqlite,
        @DataSource("postgresql") InjectableInstance<AgroalDataSource> postgresql
    )
    {
        return new Database(kind, switch (kind) {
            case SQLITE -> sqlite.get();
            case POSTGRESQL -> postgresql.get();
        });
    }
}
