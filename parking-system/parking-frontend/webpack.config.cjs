const path = require('node:path')
const HtmlWebpackPlugin = require('html-webpack-plugin')

module.exports = {
  mode: 'development',
  entry: './src/main.jsx',

  output: {
    filename: 'assets/main.js',
    publicPath: '/',
    path: path.resolve(__dirname, 'dist'),
    clean: true,
  },

  devtool: 'eval-source-map',

  devServer: {
    static: {
      directory: path.resolve(__dirname, 'public'),
    },
    port: 5173,
    hot: true,
    server: 'https',
    historyApiFallback: { disableDotRule: true },
    proxy: [{ context: ['/api'], target: 'https://localhost:8444', secure: false, changeOrigin: true, }],
  },

  resolve: {
    extensions: ['.js', '.jsx'],
  },

  module: {
    rules: [
      {
        test: /\.[jt]sx?$/,
        exclude: /node_modules/,
        use: 'babel-loader',
      },
      {
        test: /\.css$/i,
        use: ['style-loader', 'css-loader'],
      },
      {
        test: /\.(svg|png|jpe?g|gif)$/i,
        type: 'asset/resource',
      },
    ],
  },

  plugins: [
    new HtmlWebpackPlugin({
      template: './index.html',
    }),
  ],
}