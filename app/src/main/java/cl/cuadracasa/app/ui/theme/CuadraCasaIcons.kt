package cl.cuadracasa.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * Conjunto acotado de íconos Material (24dp) fuera de `material-icons-core` para evitar
 * compilar e indexar los miles de íconos de `material-icons-extended`.
 */
object CuadraCasaIcons {

    val AccountBalanceWallet: ImageVector by lazy {
        materialIcon(
            name = "AccountBalanceWallet",
            pathData = "M21,18v1c0,1.1 -0.9,2 -2,2H5c-1.11,0 -2,-0.9 -2,-2V5c0,-1.1 " +
                "0.89,-2 2,-2h14c1.1,0 2,0.9 2,2v1h-9c-1.11,0 -2,0.9 -2,2v8c0,1.1 " +
                "0.89,2 2,2h9zm-9,-2h10V8H12v8zm4,-2.5c-0.83,0 -1.5,-0.67 -1.5,-1.5 " +
                "s0.67,-1.5 1.5,-1.5 1.5,0.67 1.5,1.5 -0.67,1.5 -1.5,1.5z"
        )
    }

    val AddCard: ImageVector by lazy {
        materialIcon(
            name = "AddCard",
            pathData = "M20,4H4C2.89,4 2.01,4.89 2.01,6L2,18c0,1.11 0.89,2 2,2h10v-2H4v-6h18V6 " +
                "C22,4.89 21.11,4 20,4zM20,8H4V6h16V8zM24,17v2h-3v3h-2v-3h-3v-2h3v-3h2v3H24z"
        )
    }

    val AddCircleOutline: ImageVector by lazy {
        materialIcon(
            name = "AddCircleOutline",
            pathData = "M13,7h-2v4H7v2h4v4h2v-4h4v-2h-4V7zm-1,-5C6.48,2 2,6.48 2,12s4.48,10 " +
                "10,10 10,-4.48 10,-10S17.52,2 12,2zm0,18c-4.41,0 -8,-3.59 -8,-8s3.59,-8 " +
                "8,-8 8,3.59 8,8 -3.59,8 -8,8z"
        )
    }

    val AddLink: ImageVector by lazy {
        materialIcon(
            name = "AddLink",
            pathData = "M8,11h8v2H8V11zM20.1,12H22c0,-2.76 -2.24,-5 -5,-5h-4v1.9h4c1.71,0 " +
                "3.1,1.39 3.1,3.1zM3.9,12c0,-1.71 1.39,-3.1 3.1,-3.1h4V7H7c-2.76,0 " +
                "-5,2.24 -5,5s2.24,5 5,5h4v-1.9H7c-1.71,0 -3.1,-1.39 -3.1,-3.1z" +
                "M19,12h-2v3h-3v2h3v3h2v-3h3v-2h-3V12z"
        )
    }

    val Archive: ImageVector by lazy {
        materialIcon(
            name = "Archive",
            pathData = "M20.54,5.23l-1.39,-1.68C18.88,3.21 18.47,3 18,3H6c-0.47,0 " +
                "-0.88,0.21 -1.16,0.55L3.46,5.23C3.17,5.57 3,6.02 3,6.5V19c0,1.1 " +
                "0.9,2 2,2h14c1.1,0 2,-0.9 2,-2V6.5c0,-0.48 -0.17,-0.93 -0.46,-1.27z" +
                "M12,17.5L6.5,12H10v-2h4v2h3.5L12,17.5zM5.12,5l0.81,-1h12l0.94,1H5.12z"
        )
    }

    val BookmarkAdd: ImageVector by lazy {
        materialIcon(
            name = "BookmarkAdd",
            pathData = "M21,7h-2v2h-2V7h-2V5h2V3h2v2h2V7zM19,21l-7,-3l-7,3V5c0,-1.1 0.9,-2 " +
                "2,-2h7c-0.63,0.84 -1,1.87 -1,3c0,2.76 2.24,5 5,5c0.34,0 0.68,-0.03 " +
                "1,-0.1V21z"
        )
    }

    val BrightnessAuto: ImageVector by lazy {
        materialIcon(
            name = "BrightnessAuto",
            pathData = "M10.85,12.65h2.3L12,9l-1.15,3.65zM20,8.69V4h-4.69L12,0.69 8.69,4H4v4.69 " +
                "L0.69,12 4,15.31V20h4.69L12,23.31 15.31,20H20v-4.69L23.31,12 20,8.69z" +
                "M14.3,16l-0.7,-2h-3.2l-0.7,2H7.8L11,7h2l3.2,9h-1.9z"
        )
    }

    val Category: ImageVector by lazy {
        materialIcon(
            name = "Category",
            pathData = "M12,2l-5.5,9h11L12,2zM17.5,13c-2.49,0 -4.5,2.01 -4.5,4.5s2.01,4.5 " +
                "4.5,4.5 4.5,-2.01 4.5,-4.5 -2.01,-4.5 -4.5,-4.5zM3,21.5h8v-8H3v8z"
        )
    }

    val CloudUpload: ImageVector by lazy {
        materialIcon(
            name = "CloudUpload",
            pathData = "M19.35,10.04C18.67,6.59 15.64,4 12,4 9.11,4 6.6,5.64 5.35,8.04 " +
                "2.34,8.36 0,10.91 0,14c0,3.31 2.69,6 6,6h13c2.76,0 5,-2.24 5,-5 " +
                "0,-2.64 -2.05,-4.78 -4.65,-4.96zM14,13v4h-4v-4H7l5,-5 5,5h-3z"
        )
    }

    val ContentCopy: ImageVector by lazy {
        materialIcon(
            name = "ContentCopy",
            pathData = "M16,1H4c-1.1,0 -2,0.9 -2,2v14h2V3h12V1zm3,4H8c-1.1,0 -2,0.9 -2,2v14 " +
                "c0,1.1 0.9,2 2,2h11c1.1,0 2,-0.9 2,-2V7c0,-1.1 -0.9,-2 -2,-2zm0,16H8V7h11v14z"
        )
    }

    val ContentPaste: ImageVector by lazy {
        materialIcon(
            name = "ContentPaste",
            pathData = "M19,2h-4.18C14.4,0.84 13.3,0 12,0c-1.3,0 -2.4,0.84 -2.82,2H5c-1.1,0 " +
                "-2,0.9 -2,2v16c0,1.1 0.9,2 2,2h14c1.1,0 2,-0.9 2,-2V4c0,-1.1 -0.9,-2 " +
                "-2,-2zm-7,0c0.55,0 1,0.45 1,1s-0.45,1 -1,1 -1,-0.45 -1,-1 0.45,-1 " +
                "1,-1zm7,18H5V4h2v3h10V4h2v16z"
        )
    }

    val CurrencyExchange: ImageVector by lazy {
        materialIcon(
            name = "CurrencyExchange",
            pathData = "M12.89,11.1c-1.78,-0.59 -2.64,-0.96 -2.64,-1.9 0,-1.02 1.11,-1.39 " +
                "1.81,-1.39 1.31,0 1.79,0.99 1.9,1.34l1.58,-0.67c-0.15,-0.44 -0.82,-1.91 " +
                "-2.66,-2.23V5h-1.75v1.26c-2.6,0.56 -2.62,2.85 -2.62,2.96 0,2.27 2.25,2.91 " +
                "3.35,3.31 1.58,0.56 2.28,1.07 2.28,2.03 0,1.13 -1.05,1.61 -1.98,1.61 " +
                "-1.82,0 -2.34,-1.87 -2.4,-2.09L8.1,14.75c0.63,2.19 2.28,2.78 3.02,2.96V19 " +
                "h1.75v-1.24c0.52,-0.09 3.02,-0.59 3.02,-3.22 0,-1.39 -0.6,-2.61 -3,-3.44z" +
                "M3,21H1v-6h6v2H4.52c1.61,2.41 4.36,4 7.48,4 4.97,0 9,-4.03 9,-9h2 " +
                "c0,6.08 -4.92,11 -11,11 -3.72,0 -7.01,-1.85 -9,-4.67V21zM1,12C1,5.92 " +
                "5.92,1 12,1c3.72,0 7.01,1.85 9,4.67V3h2v6h-6V7h2.48C17.87,4.59 15.12,3 " +
                "12,3c-4.97,0 -9,4.03 -9,9H1z"
        )
    }

    val DarkMode: ImageVector by lazy {
        materialIcon(
            name = "DarkMode",
            pathData = "M12,3c-4.97,0 -9,4.03 -9,9s4.03,9 9,9 9,-4.03 9,-9c0,-0.46 -0.04,-0.92 " +
                "-0.1,-1.36 -0.98,1.37 -2.58,2.26 -4.4,2.26 -2.98,0 -5.4,-2.42 -5.4,-5.4 " +
                "0,-1.81 0.89,-3.42 2.26,-4.4C12.92,3.04 12.46,3 12,3z"
        )
    }

    val DeleteForever: ImageVector by lazy {
        materialIcon(
            name = "DeleteForever",
            pathData = "M6,19c0,1.1 0.9,2 2,2h8c1.1,0 2,-0.9 2,-2V7H6v12zm2.46,-7.12l1.41,-1.41 " +
                "L12,12.59l2.12,-2.12 1.41,1.41L13.41,14l2.12,2.12 -1.41,1.41L12,15.41 " +
                "l-2.12,2.12 -1.41,-1.41L10.59,14l-2.13,-2.12zM15.5,4l-1,-1h-5l-1,1H5v2h14V4z"
        )
    }

    val ErrorOutline: ImageVector by lazy {
        materialIcon(
            name = "ErrorOutline",
            pathData = "M11,15h2v2h-2zm0,-8h2v6h-2zm0.99,-5C6.47,2 2,6.48 2,12s4.47,10 9.99,10 " +
                "C17.52,22 22,17.52 22,12S17.52,2 11.99,2zM12,20c-4.42,0 -8,-3.58 -8,-8 " +
                "s3.58,-8 8,-8 8,3.58 8,8 -3.58,8 -8,8z"
        )
    }

    val EventRepeat: ImageVector by lazy {
        materialIcon(
            name = "EventRepeat",
            pathData = "M21,12V6c0,-1.1 -0.9,-2 -2,-2h-1V2h-2v2H8V2H6v2H5C3.9,4 3,4.9 3,6v14 " +
                "c0,1.1 0.9,2 2,2h7v-2H5V10h14v2H21zM15.64,20c0.43,1.45 1.77,2.5 3.36,2.5 " +
                "c1.93,0 3.5,-1.57 3.5,-3.5s-1.57,-3.5 -3.5,-3.5c-0.95,0 -1.82,0.38 -2.45,1 " +
                "L18,18h-4v-4l1.48,1.48C16.38,14.57 17.62,14 19,14c2.76,0 5,2.24 5,5 " +
                "s-2.24,5 -5,5c-2.42,0 -4.44,-1.72 -4.9,-4H15.64z"
        )
    }

    val FileDownload: ImageVector by lazy {
        materialIcon(
            name = "FileDownload",
            pathData = "M19,9h-4V3H9v6H5l7,7 7,-7zM5,18v2h14v-2H5z"
        )
    }

    val FilterList: ImageVector by lazy {
        materialIcon(
            name = "FilterList",
            pathData = "M10,18h4v-2h-4v2zM3,6v2h18V6H3zm3,7h12v-2H6v2z"
        )
    }

    val Insights: ImageVector by lazy {
        materialIcon(
            name = "Insights",
            pathData = "M21,8c-1.45,0 -2.26,1.44 -1.93,2.51l-3.55,3.56c-0.3,-0.09 -0.74,-0.09 " +
                "-1.04,0l-2.55,-2.55C12.27,10.45 11.46,9 10,9c-1.45,0 -2.27,1.44 -1.93,2.52 " +
                "l-4.56,4.55C2.44,15.74 1,16.55 1,18c0,1.1 0.9,2 2,2 1.45,0 2.26,-1.44 " +
                "1.93,-2.51l4.55,-4.56c0.3,0.09 0.74,0.09 1.04,0l2.55,2.55C12.73,16.55 " +
                "13.54,18 15,18c1.45,0 2.27,-1.44 1.93,-2.52l3.56,-3.55C21.56,12.26 " +
                "23,11.45 23,10c0,-1.1 -0.9,-2 -2,-2zM15,9l0.94,-2.07L18,6l-2.06,-0.93 " +
                "L15,3l-0.92,2.07L12,6l2.08,0.93L15,9zM3.5,11L4,9l2,-0.5L4,8l-0.5,-2 " +
                "L3,8 1,8.5 3,9l0.5,2z"
        )
    }

    val LightMode: ImageVector by lazy {
        materialIcon(
            name = "LightMode",
            pathData = "M12,7c-2.76,0 -5,2.24 -5,5s2.24,5 5,5 5,-2.24 5,-5 -2.24,-5 -5,-5z" +
                "M2,13h2c0.55,0 1,-0.45 1,-1s-0.45,-1 -1,-1H2c-0.55,0 -1,0.45 -1,1 " +
                "s0.45,1 1,1zm18,0h2c0.55,0 1,-0.45 1,-1s-0.45,-1 -1,-1h-2c-0.55,0 " +
                "-1,0.45 -1,1s0.45,1 1,1zM11,2v2c0,0.55 0.45,1 1,1s1,-0.45 1,-1V2 " +
                "c0,-0.55 -0.45,-1 -1,-1s-1,0.45 -1,1zm0,18v2c0,0.55 0.45,1 1,1 " +
                "s1,-0.45 1,-1v-2c0,-0.55 -0.45,-1 -1,-1s-1,0.45 -1,1zM5.99,4.58 " +
                "c-0.39,-0.39 -1.03,-0.39 -1.41,0 -0.39,0.39 -0.39,1.03 0,1.41l1.06,1.06 " +
                "c0.39,0.39 1.03,0.39 1.41,0s0.39,-1.03 0,-1.41L5.99,4.58zm12.37,12.37 " +
                "c-0.39,-0.39 -1.03,-0.39 -1.41,0 -0.39,0.39 -0.39,1.03 0,1.41l1.06,1.06 " +
                "c0.39,0.39 1.03,0.39 1.41,0 0.39,-0.39 0.39,-1.03 0,-1.41l-1.06,-1.06z" +
                "M7.05,18.36c0.39,-0.39 0.39,-1.03 0,-1.41 -0.39,-0.39 -1.03,-0.39 -1.41,0 " +
                "l-1.06,1.06c-0.39,0.39 -0.39,1.03 0,1.41s1.03,0.39 1.41,0l1.06,-1.06z" +
                "M18.36,5.99c0.39,-0.39 0.39,-1.03 0,-1.41 -0.39,-0.39 -1.03,-0.39 -1.41,0 " +
                "l-1.06,1.06c-0.39,0.39 -0.39,1.03 0,1.41s1.03,0.39 1.41,0l1.06,-1.06z"
        )
    }

    val Link: ImageVector by lazy {
        materialIcon(
            name = "Link",
            pathData = "M3.9,12c0,-1.71 1.39,-3.1 3.1,-3.1h4V7H7c-2.76,0 -5,2.24 -5,5s2.24,5 " +
                "5,5h4v-1.9H7c-1.71,0 -3.1,-1.39 -3.1,-3.1zM8,13h8v-2H8v2zm9,-6h-4v1.9h4 " +
                "c1.71,0 3.1,1.39 3.1,3.1s-1.39,3.1 -3.1,3.1h-4V17h4c2.76,0 5,-2.24 5,-5 " +
                "s-2.24,-5 -5,-5z"
        )
    }

    val OpenInNew: ImageVector by lazy {
        materialIcon(
            name = "OpenInNew",
            pathData = "M19,19H5V5h7V3H5c-1.11,0 -2,0.9 -2,2v14c0,1.1 0.89,2 2,2h14c1.1,0 " +
                "2,-0.9 2,-2v-7h-2v7zM14,3v2h3.59l-9.83,9.83 1.41,1.41L19,6.41V10h2V3h-7z",
            autoMirror = true
        )
    }

    val PersonAdd: ImageVector by lazy {
        materialIcon(
            name = "PersonAdd",
            pathData = "M15,12c2.21,0 4,-1.79 4,-4s-1.79,-4 -4,-4 -4,1.79 -4,4 1.79,4 4,4z" +
                "M6,10V7H4v3H1v2h3v3h2v-3h3v-2H6zm9,4c-2.67,0 -8,1.34 -8,4v2h16v-2 " +
                "c0,-2.66 -5.33,-4 -8,-4z"
        )
    }

    val PieChart: ImageVector by lazy {
        materialIcon(
            name = "PieChart",
            pathData = "M11,2v20c-5.07,-0.5 -9,-4.79 -9,-10s3.93,-9.5 9,-10zm2.03,0v8.99H22 " +
                "c-0.47,-4.74 -4.24,-8.52 -8.97,-8.99zm0,11.01V22c4.74,-0.47 8.5,-4.25 " +
                "8.97,-8.99h-8.97z"
        )
    }

    val RadioButtonUnchecked: ImageVector by lazy {
        materialIcon(
            name = "RadioButtonUnchecked",
            pathData = "M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2z" +
                "M12,20c-4.42,0 -8,-3.58 -8,-8s3.58,-8 8,-8 8,3.58 8,8 -3.58,8 -8,8z"
        )
    }

    val SyncProblem: ImageVector by lazy {
        materialIcon(
            name = "SyncProblem",
            pathData = "M3,12c0,2.21 0.91,4.2 2.36,5.64L3,20h6v-6l-2.24,2.24C5.68,15.15 " +
                "5,13.66 5,12c0,-2.61 1.67,-4.83 4,-5.65V4.26C5.55,5.15 3,8.27 3,12z" +
                "M11,17h2v-2h-2v2zM21,4h-6v6l2.24,-2.24C18.32,8.85 19,10.34 19,12 " +
                "c0,2.61 -1.67,4.83 -4,5.65v2.09c3.45,-0.89 6,-4.01 6,-7.74 " +
                "0,-2.21 -0.91,-4.2 -2.36,-5.64L21,4zM11,13h2V7h-2v6z"
        )
    }

    val PhotoCamera: ImageVector by lazy {
        materialIcon(
            name = "PhotoCamera",
            pathData = "M12,15.2A3.2,3.2 0,1 1,15.2 12,3.2 3.2,0 0,1 12,15.2z" +
                "M9,2L7.17,4H4C2.9,4 2,4.9 2,6v12c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V6" +
                "c0,-1.1 -0.9,-2 -2,-2h-3.17L15,2H9zM12,17c-2.76,0 -5,-2.24 -5,-5" +
                "s2.24,-5 5,-5 5,2.24 5,5 -2.24,5 -5,5z"
        )
    }

    val PhotoLibrary: ImageVector by lazy {
        materialIcon(
            name = "PhotoLibrary",
            pathData = "M22,16V4c0,-1.1 -0.9,-2 -2,-2H8c-1.1,0 -2,0.9 -2,2v12" +
                "c0,1.1 0.9,2 2,2h12c1.1,0 2,-0.9 2,-2zM11,12l2.03,2.71L16,11l4,5H8l3,-4z" +
                "M2,6v14c0,1.1 0.9,2 2,2h14v-2H4V6H2z"
        )
    }

    val PictureAsPdf: ImageVector by lazy {
        materialIcon(
            name = "PictureAsPdf",
            pathData = "M20,2H8c-1.1,0 -2,0.9 -2,2v12c0,1.1 0.9,2 2,2h12c1.1,0 2,-0.9 " +
                "2,-2V4c0,-1.1 -0.9,-2 -2,-2zm-8.5,7.5c0,0.83 -0.67,1.5 -1.5,1.5H9v2H7.5V7H10" +
                "c0.83,0 1.5,0.67 1.5,1.5v1zm5,2c0,0.83 -0.67,1.5 -1.5,1.5h-2.5V7H15" +
                "c0.83,0 1.5,0.67 1.5,1.5v3zm4,-3H19v1h1.5V11H19v2h-1.5V7h3v1.5z" +
                "M9,9.5h1v-1H9v1zM4,6H2v14c0,1.1 0.9,2 2,2h14v-2H4V6zm10,5.5h1v-3h-1v3z"
        )
    }

    val CallSplit: ImageVector by lazy {
        materialIcon(
            name = "CallSplit",
            pathData = "M14,4l2.29,2.29 -2.88,2.88 1.42,1.42 2.88,-2.88L20,10V4h-6z" +
                "M10,4H4v6l2.29,-2.29 4.71,4.7V20h2v-8.41l-5.29,-5.3L10,4z"
        )
    }

    val History: ImageVector by lazy {
        materialIcon(
            name = "History",
            pathData = "M13,3c-4.97,0 -9,4.03 -9,9H1l3.89,3.89 0.07,0.14L9,12H6c0,-3.87 " +
                "3.13,-7 7,-7s7,3.13 7,7 -3.13,7 -7,7c-1.93,0 -3.68,-0.79 -4.94,-2.06" +
                "l-1.42,1.42C8.27,19.99 10.51,21 13,21c4.97,0 9,-4.03 9,-9s-4.03,-9 -9,-9z" +
                "M12,8v5l4.28,2.54 0.72,-1.21 -3.5,-2.08V8H12z"
        )
    }

    val ReceiptLong: ImageVector by lazy {
        materialIcon(
            name = "ReceiptLong",
            pathData = "M19.5,3.5L18,2l-1.5,1.5L15,2l-1.5,1.5L12,2l-1.5,1.5L9,2L7.5,3.5" +
                "L6,2v14H3v3c0,1.66 1.34,3 3,3h12c1.66,0 3,-1.34 3,-3V2L19.5,3.5z" +
                "M15,20H6c-0.55,0 -1,-0.45 -1,-1v-1h10V20zM19,19c0,0.55 -0.45,1 -1,1" +
                "s-1,-0.45 -1,-1v-3H8V5h11V19zM9,7h6v2H9V7zM16,7h2v2h-2V7z" +
                "M9,10h6v2H9V10zM16,10h2v2h-2V10z"
        )
    }

    val TableRows: ImageVector by lazy {
        materialIcon(
            name = "TableRows",
            pathData = "M21,8H3V4h18V8zM21,10H3v4h18V10zM21,16H3v4h18V16z"
        )
    }

    val UploadFile: ImageVector by lazy {
        materialIcon(
            name = "UploadFile",
            pathData = "M14,2H6C4.9,2 4.01,2.9 4.01,4L4,20c0,1.1 0.89,2 1.99,2H18c1.1,0 " +
                "2,-0.9 2,-2V8L14,2zM18,20H6V4h7v5h5V20zM8,15.01l1.41,1.41L11,14.84V19h2 " +
                "v-4.16l1.59,1.59L16,15.01 12.01,11 8,15.01z"
        )
    }

    private fun materialIcon(
        name: String,
        pathData: String,
        autoMirror: Boolean = false
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
        autoMirror = autoMirror
    ).apply {
        addPath(
            pathData = PathParser().parsePathString(pathData).toNodes(),
            fill = SolidColor(Color.Black)
        )
    }.build()
}
