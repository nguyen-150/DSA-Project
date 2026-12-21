
public class Ray {
    public final double ox, oy, oz; // dữ liệu gốc 
    public final double dx, dy, dz; // hướng 
    public final double invDx, invDy, invDz; // số nghịch đảo

    public Ray(double ox, double oy, double oz, double dx, double dy, double dz) {
        this.ox = ox;
        this.oy = oy;
        this.oz = oz;
        // chuẩn hoá xuống thành 1, nhờ vậy t sẽ là khoảng cách thật dọc theo tia
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz); // đọ dài gốc của vector
        if (len == 0.0) {
            throw new IllegalArgumentException("Ray direction cannot be the zero vector");
        }
        // lý do chia nghịch đảo là vì để tạo 1 tia thì chia 1 lần, 1 tia có thể thử với hàng nghìn hộp nên tiết kiệm thời gian được
        this.dx = dx / len;
        this.dy = dy / len;
        this.dz = dz / len;
        // =0 thì sẽ là dấu hiệu tia song song với trục này (có xử lý bên challenge 2)
        // = -0 cũng sẽ tính
        this.invDx = (this.dx == 0.0) ? Double.POSITIVE_INFINITY : 1.0 / this.dx;
        this.invDy = (this.dy == 0.0) ? Double.POSITIVE_INFINITY : 1.0 / this.dy;
        this.invDz = (this.dz == 0.0) ? Double.POSITIVE_INFINITY : 1.0 / this.dz;
    }
}