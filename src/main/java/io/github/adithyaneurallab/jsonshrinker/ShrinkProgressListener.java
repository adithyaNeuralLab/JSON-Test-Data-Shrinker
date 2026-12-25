package io.github.adithyaneurallab.jsonshrinker;

/**
 * Optional callback invoked during shrinking when progress is made or phases transition.
 */
@FunctionalInterface
public interface ShrinkProgressListener {

    /**
     * Called with an immutable progress snapshot.
     *
     * @param progress current progress metrics and best candidate
     */
    void onProgress(ShrinkProgress progress);
}
