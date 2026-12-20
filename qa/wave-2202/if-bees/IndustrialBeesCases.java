package craftai.wave;

import craftai.wave.bees.ProductiveBeesHiveCases;
import craftai.wave.industrial.IndustrialFluidLaserCases;

/** Group-specific adapters for the existing SharedFixture, not a launcher. */
final class IndustrialBeesCases {
    private IndustrialBeesCases() {}

    static SharedFixture.Case probe(ReadonlyProbe.Plan plan) {
        return new SharedFixture.Case(plan.id(), false, (level, body) -> {
            var ticket = ReadonlyProbe.prepare(plan, level, body);
            return new SharedFixture.Program(() -> ReadonlyProbe.call(ticket),
                    receiver -> ReadonlyProbe.sink(ticket, receipt ->
                            receiver.accept((serverLevel, partner) -> ReadonlyProbe.verify(ticket, serverLevel, partner, receipt))));
        });
    }

    static SharedFixture.Case industrial(IndustrialFluidLaserCases.Case example) {
        return new SharedFixture.Case(example.id(), !example.requiresAuthorization(), (level, body) -> {
            var ticket = IndustrialFluidLaserCases.prepare(example, level, body);
            return new SharedFixture.Program(() -> IndustrialFluidLaserCases.call(ticket),
                    receiver -> IndustrialFluidLaserCases.sink(ticket, receipt ->
                            receiver.accept((serverLevel, partner) -> IndustrialFluidLaserCases.verify(ticket, serverLevel, partner, receipt))));
        });
    }

    static SharedFixture.Case bees(ProductiveBeesHiveCases.Case example) {
        return new SharedFixture.Case(example.id(), !example.requiresAuthorization(), (level, body) -> {
            var ticket = ProductiveBeesHiveCases.prepare(example, level, body);
            return new SharedFixture.Program(() -> ProductiveBeesHiveCases.call(ticket),
                    receiver -> ProductiveBeesHiveCases.sink(ticket, receipt ->
                            receiver.accept((serverLevel, partner) -> ProductiveBeesHiveCases.verify(ticket, serverLevel, partner, receipt))));
        });
    }
}
