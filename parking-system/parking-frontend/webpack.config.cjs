const { readFileSync } = require('node:fs')
const path = require('node:path')
const HtmlWebpackPlugin = require('html-webpack-plugin')

const proxyTarget = process.env.SEP_PROXY_TARGET
const pfx = process.env.SEP_TLS_PFX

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
    host: process.env.SEP_LISTEN_HOST,
    port: 5173,
    hot: true,
    server: pfx
      ? { type: 'https', options: { pfx: readFileSync(pfx), passphrase: process.env.SEP_TLS_PASSWORD } }
      : 'https',
    historyApiFallback: { disableDotRule: true },
    proxy: [{
      context: ['/api'],
      target: proxyTarget ?? 'https://localhost:8444',
      secure: Boolean(proxyTarget),
      changeOrigin: true,
    }],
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