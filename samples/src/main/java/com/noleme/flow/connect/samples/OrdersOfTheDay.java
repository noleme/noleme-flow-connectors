package com.noleme.flow.connect.samples;

import com.noleme.flow.Concurrency;
import com.noleme.flow.Flow;
import com.noleme.flow.connect.commons.step.CommonsGunzip;
import com.noleme.flow.connect.commons.step.CommonsJsonValues;
import com.noleme.flow.connect.dflib.step.DflibFilterRows;
import com.noleme.flow.connect.dflib.step.DflibGatherTable;
import com.noleme.flow.connect.dflib.step.DflibStackTables;
import com.noleme.flow.connect.module.secret.EnvironmentSecretResolver;
import com.noleme.flow.connect.module.settings.Secret;
import com.noleme.flow.connect.s3.S3Store;
import com.noleme.flow.connect.s3.slice.S3OpenObjects;
import com.noleme.flow.connect.s3.step.S3ObjectNamed;
import com.noleme.flow.io.output.Recipient;
import java.net.URI;
import java.time.LocalDate;
import java.util.Optional;
import org.dflib.DataFrame;
import software.amazon.awssdk.services.s3.S3Client;

/**
 * Reads one day of orders, and separates those that can be right from the others.
 */
public final class OrdersOfTheDay
{
    public record Results(Recipient<DataFrame> right, Recipient<DataFrame> wrong) {}

    public static Results of(S3Client store, LocalDate day)
    {
        var orders = Flow.from(() -> day)
            .pipe(new S3ObjectNamed<>("orders", "{}/"))
            .pipe(new S3OpenObjects(store, 3)).content()
            .open(new CommonsGunzip())
            .stream(new CommonsJsonValues())
            .accumulate(new DflibGatherTable<>())
            .accumulate(new DflibStackTables());

        var rightResult = orders
            .pipe(new DflibFilterRows("long(amount) > 0"))
            .collect();
        var wrongResult = orders
            .pipe(new DflibFilterRows("long(amount) <= 0"))
            .collect();

        return new Results(rightResult, wrongResult);
    }

    public static void main(String[] args) throws Exception
    {
        var secrets = new EnvironmentSecretResolver("FLOW_SECRET_");
        try (var store = new S3Store(
            Optional.of(URI.create("http://localhost:8334")), // endpoint
            "us-east-1", // region
            Optional.of(new Secret("LOCAL_USER")), // accessKey
            Optional.of(new Secret("LOCAL_PASSWORD")), // secretKey
            Optional.empty(), // sessionToken
            Optional.empty() // timeout
        ).open(secrets)) {
            var results = of(store, LocalDate.parse("2026-12-25"));
            var output = Flow.createParallel(Concurrency.of(4), results.right(), results.wrong()).run();
            System.out.println("right: " + output.get(results.right()));
            System.out.println("wrong: " + output.get(results.wrong()));
        }
    }
}
