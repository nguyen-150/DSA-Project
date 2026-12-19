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

    public Decision decide(double[] d, double radius) {
        double front = minFront(d);
        double right = Math.min(CAP, (at(d, 53) + at(d, 54) + at(d, 55)) / 3.0);   // -90
        double rightFront = Math.min(CAP, at(d, 63));                              // -45
        double rightBack = Math.min(CAP, at(d, 45));                               // -135

        boolean canMove = front > STEP + radius + 0.1;

        // 1) phía trước bị chặn: rẽ trái
        if (front < FRONT_TURN) {
            return new Decision(MAX_TURN_DEG, canMove && front > FRONT_TURN * 0.8, front);
        }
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
