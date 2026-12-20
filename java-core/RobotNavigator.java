/**
 * Điều hướng bám tường phải (right-hand rule) chỉ dựa trên mảng khoảng cách lidar.
 * d[i] là khoảng cách của tia ở góc tương đối i * 5 độ so với hướng robot (i = 0 là phía trước,
 * i = 18 là bên trái +90, i = 54 là bên phải -90). Khoảng cách = tMax nếu tia trượt.
 * Mê cung "hoàn hảo" có mọi tường nối với tường biên nên bám tường phải chắc chắn tới mọi ô.
 */
public class RobotNavigator {
    public static final double STEP = 0.25;          // quãng đường mỗi khung hình
    public static final double MAX_TURN_DEG = 20.0;  // góc xoay tối đa mỗi khung hình
    public static final double SIDE_TARGET = 0.9;    // khoảng cách mong muốn tới tường phải (giữa hành lang rộng 1.8)

    private static final double KP = 45.0;           // độ/m theo sai lệch khoảng cách
    private static final double KA = 25.0;           // độ/m theo sai lệch song song (damping)
    private static final double FRONT_TURN = 1.0;    // phía trước gần hơn mức này thì rẽ trái
    private static final double CAP = 3.0;           // chặn khoảng cách khi tính điều khiển
    private static final double OPEN_RIGHT = 1.6;    // bên phải thoáng hơn mức này là có lối rẽ phải
    private static final double OPEN_SIDE = 1.6;     // trung bình cung chéo trước-trái / trước-phải lớn hơn mức này là "thoáng"

    /** Hướng xoay đang giữ khi phía trước bị chặn mà cả hai bên đều kín (ngõ cụt thật): -1 phải, +1 trái, 0 chưa chọn. */
    private int pivotDir = 0;

    public static final class Decision {
        public final double turnDeg;       // góc xoay (dương = sang trái, theo chiều tăng của heading)
        public final boolean move;         // có tiến lên trong khung hình này không
        public final double minFront;      // khoảng cách phía trước nhỏ nhất (cung +-15 độ)
        Decision(double turnDeg, boolean move, double minFront) {
            this.turnDeg = turnDeg;
            this.move = move;
            this.minFront = minFront;
        }
    }

    private static double at(double[] d, int rel) {
        int n = d.length;
        return d[((rel % n) + n) % n];
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    public static double minFront(double[] d) {
        double m = Double.POSITIVE_INFINITY;
        for (int k = -3; k <= 3; k++) m = Math.min(m, at(d, k));   // +-15 độ
        return m;
    }

    private static double meanRange(double[] d, int from, int to) {
        double sum = 0.0;
        for (int k = from; k <= to; k++) sum += Math.min(CAP, at(d, k));
        return sum / (to - from + 1);
    }

    public Decision decide(double[] d, double radius) {
        double front = minFront(d);
        double right = Math.min(CAP, (at(d, 53) + at(d, 54) + at(d, 55)) / 3.0);   // -90
        double rightFront = Math.min(CAP, at(d, 63));                              // -45
        double rightBack = Math.min(CAP, at(d, 45));                               // -135

        boolean canMove = front > STEP + radius + 0.1;

        // 1) phía trước bị chặn: chọn hướng rẽ theo bên nào thoáng (quy tắc tay phải: ưu tiên phải, rồi trái).
        //    Trước đây luôn rẽ trái, nên khi tường chắn nằm ở trái-trước robot tự rẽ đâm vào tường
        //    rồi xoay tại chỗ 180 độ như thể gặp ngõ cụt dù còn lối đi.
        if (front < FRONT_TURN) {
            double leftMean = meanRange(d, 4, 10);      // +20..+50 độ
            double rightMean = meanRange(d, -10, -4);   // -50..-20 độ
            double turn;
            if (rightMean > OPEN_SIDE) {
                turn = -MAX_TURN_DEG;
                pivotDir = 0;
            } else if (leftMean > OPEN_SIDE) {
                turn = MAX_TURN_DEG;
                pivotDir = 0;
            } else {
                // cả hai bên đều kín: ngõ cụt thật, giữ nguyên một hướng xoay để không dao động
                if (pivotDir == 0) pivotDir = (rightMean >= leftMean) ? -1 : 1;
                turn = pivotDir * MAX_TURN_DEG;
            }
            return new Decision(turn, canMove && front > FRONT_TURN * 0.8, front);
        }
        pivotDir = 0;
        // 2) bên phải có lối rẽ: rẽ phải (đứng ngang lối rẽ mới rẽ, để không cắt góc tường)
        if (at(d, 54) > OPEN_RIGHT && at(d, 63) > OPEN_RIGHT * 1.2 && at(d, 45) > OPEN_RIGHT * 1.2) {
            return new Decision(-MAX_TURN_DEG, canMove, front);
        }
        // 3) bám tường phải: giữ khoảng cách và song song
        double turn = -(KP * (right - SIDE_TARGET) + KA * (rightFront - rightBack));
        turn = clamp(turn, -MAX_TURN_DEG, MAX_TURN_DEG);
        return new Decision(turn, canMove, front);
    }
}
