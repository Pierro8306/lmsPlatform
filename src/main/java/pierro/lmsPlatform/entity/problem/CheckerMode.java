package pierro.lmsPlatform.entity.problem;

public enum CheckerMode {
    WHITESPACE, // So từng dòng: bỏ khoảng trắng cuối dòng, đồng nhất \r\n/\r -> \n, bỏ dòng trống ở cuối
    TOKEN,      // So từng token (bỏ qua khác biệt khoảng trắng/xuống dòng); nếu epsilon > 0 thì so số thực với sai số
    STRICT;     // Khớp tuyệt đối từng ký tự (kể cả khoảng trắng đầu/cuối dòng, dòng trống, \r\n vs \n)

    /** Chuẩn hóa mode khi bị null (tương thích dữ liệu cũ và request cũ chỉ gửi epsilon). */
    public static CheckerMode resolve(CheckerMode mode, double epsilon) {
        return mode != null ? mode : (epsilon > 0 ? TOKEN : WHITESPACE);
    }
}
