package cm.mediflux.common;

import java.util.List;

/** Page de résultats. */
public record PageResult<T>(List<T> items, int page, int size, long total) {

    public static int clampSize(Integer size) {
        if (size == null || size <= 0) {
            return 25;
        }
        return Math.min(size, 200);
    }

    public static int clampPage(Integer page) {
        return page == null || page < 0 ? 0 : page;
    }
}
