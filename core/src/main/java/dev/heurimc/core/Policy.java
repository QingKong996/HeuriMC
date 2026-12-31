package dev.heurimc.core;

@FunctionalInterface
public interface Policy {
    Controls decide(Observation observation);
}
